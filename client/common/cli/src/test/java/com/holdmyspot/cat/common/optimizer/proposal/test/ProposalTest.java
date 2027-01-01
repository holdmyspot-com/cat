package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PluginInfo;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationProcedure;
import com.holdmyspot.cat.common.optimizer.campaign.ContractIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Cell;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.Assertion;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.CapabilityRanking;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.runner.HookRead;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.DerivedSource;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.OnToolFailure;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ProfileCatalog;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.Replaced;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValue;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.ValueGenerator;
import com.holdmyspot.cat.common.optimizer.contract.ValueGenerators;
import com.holdmyspot.cat.common.optimizer.contract.VariableDeclaration;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint.Finding;
import com.holdmyspot.cat.common.optimizer.execution.AssertionLint.ProblemType;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite;
import com.holdmyspot.cat.common.optimizer.execution.GuardPilot;
import com.holdmyspot.cat.common.optimizer.execution.PilotResult;
import com.holdmyspot.cat.common.optimizer.execution.PilotTrial;
import com.holdmyspot.cat.common.optimizer.execution.test.FixedCalibrator;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintCheck;
import com.holdmyspot.cat.common.optimizer.lint.LintFailure;
import com.holdmyspot.cat.common.optimizer.lint.LintFinding;
import com.holdmyspot.cat.common.optimizer.lint.LintRecordFile;
import com.holdmyspot.cat.common.optimizer.lint.LintRepair;
import com.holdmyspot.cat.common.optimizer.lint.LintRevision;
import com.holdmyspot.cat.common.optimizer.lint.LintState;
import com.holdmyspot.cat.common.optimizer.lint.ProposalRevision;
import com.holdmyspot.cat.common.optimizer.lint.ProposalRevision.RemovedCondition;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.port.AssertionEvaluatorTiers;
import com.holdmyspot.cat.common.optimizer.port.HookRegistration;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.Conflict;
import com.holdmyspot.cat.common.optimizer.proposal.BlockedEditReport;
import com.holdmyspot.cat.common.optimizer.proposal.BlockedEditFinding;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal.ExampleEvaluation;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal.TestReport;
import com.holdmyspot.cat.common.optimizer.proposal.DraftChange;
import com.holdmyspot.cat.common.optimizer.proposal.DraftDirectory;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport;
import com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatorTemplate;
import com.holdmyspot.cat.common.optimizer.proposal.OutputFile;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionChecks;
import com.holdmyspot.cat.common.optimizer.proposal.AssertionExampleCheck;
import com.holdmyspot.cat.common.optimizer.proposal.ProposalCheck;
import com.holdmyspot.cat.common.optimizer.proposal.PluginCheck;
import com.holdmyspot.cat.common.optimizer.proposal.PluginMapping;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import com.holdmyspot.cat.common.optimizer.proposal.Proposal;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.RegressionScenarios;
import com.holdmyspot.cat.common.optimizer.proposal.ScopeCondition;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionPlan;
import com.holdmyspot.cat.common.optimizer.report.CellTierReport;
import com.holdmyspot.cat.common.optimizer.report.RemainingWork;
import com.holdmyspot.cat.common.optimizer.report.ReportEvidence;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;
import com.holdmyspot.cat.common.optimizer.statistics.CapCalibrationException;
import com.holdmyspot.cat.common.optimizer.workspace.LinkReport;
import com.holdmyspot.cat.common.optimizer.workspace.ReferencedFiles;
import com.holdmyspot.cat.common.secrets.PromptTemplateSecrets;
import com.holdmyspot.cat.common.test.SparseFiles;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.testng.annotations.AfterClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@link ContractAuthorProtocol} and {@link Proposal}: contract author output in, the complete proposal out.
 */
public final class ProposalTest
{
	private static final String FIXTURE_EVALUATOR_REASON = "This fixture's assertion cannot be decided from " +
		"the trial record by a built-in tool.";
	/**
	 * The property that earlier versions of the contract author prompt named for the profiles of a described scope.
	 */
	private static final String EARLIER_PROFILES_PROPERTY = "certification_profiles";
	private static final Path PROMPT_SYSTEM = Path.of("/staged/incumbent").toAbsolutePath();
	/**
	 * The campaign's target prompt file.
	 */
	private static final Path TARGET = PROMPT_SYSTEM.resolve("CLAUDE.md");
	/**
	 * The format of a recorded scenario that predates prompt test directories.
	 */
	private static final RegressionScenarios.Format EARLIER = new RegressionScenarios.Earlier(
		"scenario.md: the scenario has no ## Variables section");
	/**
	 * The source file of the {@code safety} requirement.
	 */
	private static final String RULES_SAFETY = "rules/safety.md";
	/**
	 * The citation of a recorded scenario of {@code rules/safety.md} in an earlier format.
	 */
	private static final String REPORTED = ".cat/tests/rules/safety/reported.md";
	/**
	 * The citation of a recorded scenario of {@code rules/style.md} in an earlier format.
	 */
	private static final String ANALOGOUS = ".cat/tests/rules/style/analogous.md";
	private static final String OBSERVED = "hook: .claude/hooks/session-start.sh\nskill: release-notes";
	private static final TrialProfile ROLE = new TrialProfile("role-model", "xhigh");
	private static final ProfileEvidence PROFILES = new ProfileEvidence(ContractFixtures.ONE_PROFILE,
		ContractFixtures.ranking(ContractFixtures.ONE_PROFILE), Map.of());
	/**
	 * The salt of the derived proposals.
	 */
	private static final long SALT = ContractFixtures.SALT;
	/**
	 * The target prompt file, which the control source empties.
	 */
	private static final Path CONTROL_FILE = Path.of("prompts/main.md");
	/**
	 * Stands for the contract author session's project directory in an output that a test writes.
	 */
	private static final String STAGED = "/results/contract-author/project";
	/**
	 * The launcher that provides the contract tools.
	 */
	private static final Path LAUNCHER = Path.of("/opt/cat/bin/prompt-optimizer").toAbsolutePath();
	/**
	 * Returns no tool-output limit for any profile, as for a harness whose limit is not known.
	 */
	private static final Function<TrialProfile, OptionalLong> UNKNOWN_LIMIT = profile -> OptionalLong.empty();
	/**
	 * Holds the projects of the sessions that the tests create.
	 */
	private final TemporaryDirectories directories = new TemporaryDirectories();
	private final JsonMapper json = JsonMapper.builder().build();
	private final ProposalSchema schema = new ProposalSchema(json);
	private final EvaluatorTemplate evaluator = new EvaluatorTemplate(json, ROLE);
	private final ContractAuthorProtocol contractAuthor = new ContractAuthorProtocol(json, schema, evaluator,
		new RegressionScenarios(PROMPT_SYSTEM, List.of()), TARGET, null, true, List.of(), LAUNCHER, UNKNOWN_LIMIT);

	/**
	 * Creates the test fixture.
	 */
	public ProposalTest()
	{
	}

	/**
	 * Returns the text of a contract author output fixture.
	 *
	 * @param name the file name in this class's package
	 * @return the text
	 */
	private static String fixture(String name)
	{
		try (InputStream in = ProposalTest.class.getResourceAsStream(name))
		{
			if (in == null)
				throw new UncheckedIOException(new IOException("Missing test resource " + name));
			return new String(in.readAllBytes(), UTF_8);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Returns text in which the user's project is named by its absolute path, which starts with a drive on Windows.
	 *
	 * @param text text that names the user's project {@code /staged/incumbent}
	 * @return the text with each {@code /staged/incumbent} replaced by the project's absolute path
	 */
	private static String incumbent(String text)
	{
		return text.replace("/staged/incumbent", PROMPT_SYSTEM.toString());
	}

	/**
	 * Returns a completed contract author session that wrote its output to its output file. The session's project
	 * directory replaces each occurrence of {@link #STAGED} in the output.
	 *
	 * @param output the content of the output file
	 * @return the session's result
	 */
	private SessionResult.Completed session(String output)
	{
		return session(output, Path.of("CLAUDE.md"), Map.of());
	}

	/**
	 * Returns a completed contract author session that wrote its proposal file and its draft directory. Each prompt
	 * test of the output that holds its scenario inline is written as files to the draft directory. The session's
	 * project directory replaces each occurrence of {@link #STAGED} in the output.
	 *
	 * @param output   the contract author output
	 * @param target   the campaign's target, relative to the project, in whose test directory a new prompt test is
	 *                 written
	 * @param recorded the directory of each recorded prompt test, by its citation, which a test that cites it is
	 *                 written to
	 * @return the session's result
	 */
	private SessionResult.Completed session(String output, Path target, Map<String, Path> recorded)
	{
		try
		{
			Path initialProject = directories.add(Files.createTempDirectory("contract-author-initial-"));
			Path effects = directories.add(Files.createTempDirectory("contract-author-project-"));
			write(effects, initialProject, output, target, recorded);
			return session(effects, initialProject, "The proposal is in " + OutputFile.name(initialProject) + ".");
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Writes a contract author output to a session's project as its proposal file and its draft directory.
	 *
	 * @param effects        the session's project after the session
	 * @param initialProject the session's project before the session
	 * @param output         the contract author output
	 * @param target         the campaign's target, relative to the project
	 * @param recorded       the directory of each recorded prompt test, by its citation
	 * @throws IOException if a file cannot be written
	 */
	private void write(Path effects, Path initialProject, String output, Path target, Map<String, Path> recorded)
		throws IOException
	{
		// The output is JSON text, so a Windows path's separators must be escaped
		String escaped = effects.toString().replace("\\", "\\\\");
		String proposalFile = DraftFixtures.write(json, output.replace(STAGED, escaped),
			effects.resolve(DraftDirectory.name(initialProject)), target, recorded);
		Files.writeString(effects.resolve(OutputFile.name(initialProject)), proposalFile, UTF_8);
	}

	/**
	 * Returns a completed contract author session.
	 *
	 * @param effects the session's project after the session
	 * @param initialProject the session's project before the session
	 * @param response the session's final response
	 * @return the session's result
	 */
	private static SessionResult.Completed session(Path effects, Path initialProject, String response)
	{
		return new SessionResult.Completed(Path.of("/results/contract-author/artifacts/transcript.jsonl").toAbsolutePath(),
			List.of(List.of("I will inspect the prompt system.", response)), effects, initialProject, "model", null,
			null, List.of(), OBSERVED, List.of());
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
	 * Verifies that only the final message of the last turn can supply a structured session result.
	 */
	@Test
	public void structuredOutputUsesLastFinalMessage()
	{
		// Requirement: R-C12
		JsonResponse responses = new JsonResponse(json);
		SessionResult.Completed earlier = session(Path.of(STAGED),
			Path.of("/results/contract-author/initial-project").toAbsolutePath(), "{\"answer\":1}");
		SessionResult.Completed invalidFinal = new SessionResult.Completed(earlier.transcript(),
			List.of(List.of("{\"answer\":1}"), List.of("{\"answer\":2}", "No structured output.")),
			earlier.effects(), earlier.initialProject(), earlier.model(), null, null, List.of(), OBSERVED, List.of());
		requireThat(responses.parseFinalResponse(invalidFinal), "invalidFinal").isEmpty();
		SessionResult.Completed validFinal = new SessionResult.Completed(earlier.transcript(),
			List.of(List.of("{\"answer\":1}"), List.of("Working.", "{\"answer\":2}")), earlier.effects(),
			earlier.initialProject(),
			earlier.model(), null, null, List.of(), OBSERVED, List.of());
		requireThat(responses.parseFinalResponse(validFinal).orElseThrow().get("answer").asInt(), "finalAnswer").
			isEqualTo(2);
	}

	/**
	 * Returns the valid contract author output with one change.
	 *
	 * @param change edits the output
	 * @return the output as JSON text
	 */
	private String changedDerivation(Consumer<ObjectNode> change)
	{
		ObjectNode output = (ObjectNode) json.readTree(fixture("derivation.json"));
		change.accept(output);
		return json.writeValueAsString(output);
	}

	/**
	 * Returns the contract that {@code derivation.json} describes, with CAT's evaluator fields.
	 *
	 * @return the contract
	 */
	private Contract expectedContract()
	{
		Contract fixture = ContractFixtures.contract();
		List<PromptTest> tests = new ArrayList<>();
		for (PromptTest test : fixture.tests())
		{
			List<com.holdmyspot.cat.common.optimizer.contract.MappedAssertion> assertions = new ArrayList<>();
			for (com.holdmyspot.cat.common.optimizer.contract.MappedAssertion mapped : test.assertions())
			{
				Assertion assertion = mapped.assertion();
				// The scenario of an evaluated assertion declares the actions scope
				EvidenceScope scope = null;
				if (assertion.tool() == null || assertion.onToolFailure() == OnToolFailure.EVALUATOR)
					scope = EvidenceScope.ACTIONS;
				assertions.add(new com.holdmyspot.cat.common.optimizer.contract.MappedAssertion(new Assertion(
					assertion.id(), assertion.kind(), assertion.tool(), assertion.onToolFailure(), assertion.statement(),
					FIXTURE_EVALUATOR_REASON, scope), mapped.requirementId()));
			}
			tests.add(new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
				test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(),
				test.uncoveredInteractions(), test.variables(), test.committedTestCases(), test.testCases(), assertions,
				test.regressionScenarios(), test.workspaceFiles(), Optional.empty()));
		}
		return new Contract(fixture.requirements(), tests, fixture.profiles(),
			evaluator.profile("The response follows the requirement.", "Pass only if every rubric item holds."),
			fixture.limitations(), fixture.minimumPassRate(), fixture.salt());
	}

	/**
	 * Returns a contract whose prompt tests do not name their directories in a draft directory, so that it can be
	 * compared with a contract that a test builds.
	 *
	 * @param contract a contract
	 * @return the contract without its prompt tests' drafts
	 */
	private static Contract withoutDrafts(Contract contract)
	{
		List<PromptTest> tests = new ArrayList<>();
		for (PromptTest test : contract.tests())
		{
			tests.add(new PromptTest(test.id(), test.riskRank(), test.requirementIds(), test.absentTriggers(),
				test.applicability(), test.turns(), test.timeLimit(), test.expectedBehaviour(),
				test.uncoveredInteractions(), test.variables(), test.committedTestCases(), test.testCases(),
				test.assertions(), test.regressionScenarios(), test.workspaceFiles(), Optional.empty()));
		}
		return new Contract(contract.requirements(), tests, contract.profiles(), contract.evaluator(),
			contract.limitations(), contract.minimumPassRate(), contract.salt());
	}

	/**
	 * Returns the proposal of the valid contract author output for a fresh campaign.
	 *
	 * @param links the symbolic links
	 * @return the proposal
	 * @throws InvalidProposalException if the fixture is invalid
	 */
	private Proposal proposal(LinkReport links) throws InvalidProposalException
	{
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		return Proposal.of(derived, new Builder().build(), links, CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
	}

	/**
	 * Returns a link report with no links.
	 *
	 * @return the report
	 */
	private static LinkReport noLinks()
	{
		FileInventory inventory = new FileInventory(Path.of("/project").toAbsolutePath(), Map.of());
		return LinkReport.of(inventory, new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory));
	}

	/**
	 * Returns a link report with a link inside the project, a link to a read-only external file and, optionally, a
	 * link that forms a cycle.
	 *
	 * @param cycle {@code true} to add the cycle
	 * @return the report
	 */
	private static LinkReport links(boolean cycle)
	{
		FileEntry.RegularFile file = new FileEntry.RegularFile(Sha256.of("text".getBytes(UTF_8)),
			PosixFilePermissions.fromString("rw-r--r--"));
		Map<Path, FileEntry> entries = new HashMap<>(Map.of(
			Path.of("prompts/main.md"), file,
			Path.of("alias.md"), new FileEntry.SymbolicLink(Path.of("prompts/main.md")),
			Path.of("shared.md"), new FileEntry.SymbolicLink(Path.of("/shared/rules.md").toAbsolutePath()),
			Path.of("/shared/rules.md").toAbsolutePath(), file));
		if (cycle)
		{
			entries.put(Path.of("loop-a.md"), new FileEntry.SymbolicLink(Path.of("loop-b.md")));
			entries.put(Path.of("loop-b.md"), new FileEntry.SymbolicLink(Path.of("loop-a.md")));
		}
		FileInventory inventory = new FileInventory(Path.of("/project").toAbsolutePath(), entries);
		return LinkReport.of(inventory, new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory));
	}

	/**
	 * Verifies that the contract author's first session works in the prompt system, so the harness loads it as in
	 * production; that its one turn carries an output schema in which CAT's evaluator fields are absent and the contract
	 * author's findings are required; and that the same turn names the proposal file, the draft directory and the
	 * launcher, so that the author writes each file as it settles it instead of in a separate output turn.
	 */
	@Test
	public void requestCarriesTheContractAuthorSchema()
	{
		// Requirement: R-E20
		// Requirement: R-E13
		// Requirement: R-I92
		SessionRequest request = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(), SALT);

		requireThat(request.role(), "role").isEqualTo(SessionRole.CONTRACT_AUTHOR);
		requireThat(request.part(), "part").isEqualTo(Part.DEVELOPMENT);
		requireThat(request.source(), "source").isEqualTo(PROMPT_SYSTEM);
		requireThat(request.turns().size(), "turns.size()").isEqualTo(1);
		String prompt = request.turns().getFirst();
		requireThat(prompt, "prompt").contains("Previous proposal:\n\nnone\n").contains("User feedback:\n\nnone\n").
			contains(OutputFile.name(PROMPT_SYSTEM)).contains(DraftDirectory.name(PROMPT_SYSTEM)).
			contains(LAUNCHER + " contract check");
		JsonNode outputSchema = readOutputSchema(prompt);
		JsonNode evaluatorProperties = outputSchema.get("properties").get("evaluator").get("properties");
		requireThat(List.copyOf(evaluatorProperties.propertyNames()), "evaluator.properties").
			isEqualTo(List.of("rubric", "decision_rule"));
		List<String> required = outputSchema.get("required").valueStream().map(JsonNode::asString).toList();
		requireThat(required, "required").contains("scope_conditions").contains("requirements").
			doesNotContain("derived_sources");
		for (ValueGenerator generator : ValueGenerators.all())
			requireThat(prompt, "prompt").contains(generator.describe());
	}

	/**
	 * Reads the schema from the contract author's Output section, which the instruction to check the files follows.
	 *
	 * @param prompt the contract author's rendered prompt
	 * @return the output schema
	 */
	private JsonNode readOutputSchema(String prompt)
	{
		int start = prompt.indexOf('{', prompt.indexOf("### Output"));
		int end = prompt.indexOf("\n\nBefore you end the turn", start);
		return json.readTree(prompt.substring(start, end));
	}

	/**
	 * Verifies that a contract author output in a Markdown code fence becomes the contract it describes, with CAT's
	 * evaluator model, prompt and result schema, and that the contract author's findings and the observed prompt sources
	 * are kept.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 */
	@Test
	public void derivesTheProposalFromItsFile() throws InvalidProposalException
	{
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM,
			PROFILES, Set.of(), SALT);

		requireThat(withoutDrafts(derived.contract()), "contract").isEqualTo(expectedContract());
		for (PromptTest test : derived.contract().tests())
		{
			requireThat(test.draft().orElseThrow().directory(), "directory").
				isEqualTo(Path.of(".cat/tests/CLAUDE").resolve(test.id()));
		}
		requireThat(derived.contract().evaluator().profile(), "evaluator.profile").isEqualTo(ROLE);
		requireThat(derived.contract().evaluator().prompt(), "evaluator.prompt").
			isEqualTo(PromptTemplate.load("/optimizer/evaluator/evaluator.md").text());
		requireThat(json.readTree(derived.contract().evaluator().resultSchema()), "evaluator.resultSchema").
			isEqualTo(json.readTree(PromptTemplateSecrets.getPromptTemplateAccess().
				readResource("/optimizer/evaluator/verdict.schema.json")));
		requireThat(derived.derivedSources(), "derivedSources").isEmpty();
		requireThat(derived.scopeConditions(), "scopeConditions").isEqualTo(List.of(new ScopeCondition(
			Outcome.UNSUPPORTED_OUTPUT, List.of("r1"), "CLAUDE.md asks for a diagram image with every summary.")));
		requireThat(derived.observedSources(), "observedSources").isEqualTo(OBSERVED);
	}

	/**
	 * Verifies that conflict quotations, resolutions and recommendation reasons name the user's project in both
	 * accepted findings and the derivation saved for later reads.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 */
	// Requirement: R-C13
	@Test
	public void rewritesConflictProjectPaths() throws InvalidProposalException
	{
		String output = changedDerivation(root ->
		{
			ObjectNode conflict = root.putArray("conflicts").addObject();
			conflict.putArray("requirement_ids").add("r1").add("r2");
			conflict.put("evidence", "[AGENTS.md:6](/results/contract-author/project/AGENTS.md:6) contradicts " +
				"/results/contract-author/project/rules/safety.md.");
			conflict.putArray("resolutions").add("Edit /results/contract-author/project/AGENTS.md.").
				add("Edit [safety.md](/results/contract-author/project/rules/safety.md).");
			conflict.put("recommended", 1);
			conflict.put("reason", "Keeps [AGENTS.md](/results/contract-author/project/AGENTS.md) and " +
				"/results/contract-author/project/rules/safety.md consistent.");
		});

		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		Conflict expected = new Conflict(List.of("r1", "r2"),
			incumbent("[AGENTS.md:6](/staged/incumbent/AGENTS.md:6) contradicts /staged/incumbent/rules/safety.md."),
			List.of(incumbent("Edit /staged/incumbent/AGENTS.md."),
				incumbent("Edit [safety.md](/staged/incumbent/rules/safety.md).")), 1,
			incumbent("Keeps [AGENTS.md](/staged/incumbent/AGENTS.md) and /staged/incumbent/rules/safety.md consistent."));
		requireThat(derived.conflicts(), "conflicts").isEqualTo(List.of(expected));
		requireThat(derived.derivation(), "derivation").doesNotContain("/results/contract-author/project");
		requireThat(contractAuthor.proposal(derived.derivation(), derived.draft(), OBSERVED, PROFILES, SALT).conflicts(),
			"storedConflicts"). isEqualTo(List.of(expected));
	}

	/**
	 * Verifies that scope evidence names the user's project in links and bare paths before it is saved.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 */
	// Requirement: R-C13
	@Test
	public void rewritesScopeProjectPaths() throws InvalidProposalException
	{
		String output = changedDerivation(root -> ((ObjectNode) root.get("scope_conditions").get(0)).
			put("evidence", "[CLAUDE.md:2](/results/contract-author/project/CLAUDE.md:2) loads " +
				"/results/contract-author/project/rules/images.md."));

		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		ScopeCondition expected = new ScopeCondition(Outcome.UNSUPPORTED_OUTPUT, List.of("r1"),
			incumbent("[CLAUDE.md:2](/staged/incumbent/CLAUDE.md:2) loads /staged/incumbent/rules/images.md."));
		requireThat(derived.scopeConditions(), "scopeConditions").isEqualTo(List.of(expected));
		requireThat(derived.derivation(), "derivation").doesNotContain("/results/contract-author/project");
		requireThat(contractAuthor.proposal(derived.derivation(), derived.draft(), OBSERVED, PROFILES,
			SALT).scopeConditions(),
			"storedScope"). isEqualTo(List.of(expected));
	}

	/**
	 * Verifies that ordinary prose and paths to session artifacts outside its project directory remain unchanged.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 */
	// Requirement: R-C13
	@Test
	public void preservesOtherFindingText() throws InvalidProposalException
	{
		String evidence = "[transcript](/results/contract-author/artifacts/transcript.jsonl) explains the conflict.";
		Conflict expected = new Conflict(List.of("r1", "r2"), evidence,
			List.of("Exempt explanations.", "Drop brevity."), 1, "Keeps the most intent.");
		String output = changedDerivation(root ->
		{
			ObjectNode conflict = root.putArray("conflicts").addObject();
			conflict.putArray("requirement_ids").add("r1").add("r2");
			conflict.put("evidence", evidence);
			conflict.putArray("resolutions").add("Exempt explanations.").add("Drop brevity.");
			conflict.put("recommended", 1);
			conflict.put("reason", "Keeps the most intent.");
		});

		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		requireThat(derived.conflicts(), "conflicts").isEqualTo(List.of(expected));
		requireThat(derived.scopeConditions().getFirst().evidence(), "scopeEvidence").
			isEqualTo("CLAUDE.md asks for a diagram image with every summary.");
		requireThat(json.readTree(derived.derivation()).at("/conflicts/0/evidence").asString(), "storedEvidence").
			isEqualTo(evidence);
	}

	/**
	 * Supplies proposal file text locations displayed alongside the conflict and scope findings.
	 *
	 * @return JSON pointers to prose, sources, a prompt test's applicability and uncovered interactions, and the
	 *   evaluator's fields
	 */
	@DataProvider
	public Object[][] proposalTextLocations()
	{
		return new Object[][]
		{
			{"/requirements/0/description"}, {"/requirements/0/source"},
			{"/tests/0/applicability"},
			{"/tests/1/uncovered_interactions/0"},
			{"/evaluator/rubric"}, {"/evaluator/decision_rule"}, {"/limitations/0"}
		};
	}

	/**
	 * Verifies that all displayed proposal file prose is rewritten in the saved derivation and accepted again with
	 * the user's paths, including nested arrays.
	 *
	 * @param pointer the location of the text in the contract author output
	 * @throws InvalidProposalException if the output is rejected
	 */
	// Requirement: R-C13
	@Test(dataProvider = "proposalTextLocations")
	public void rewritesOtherProposalText(String pointer) throws InvalidProposalException
	{
		ObjectNode output = (ObjectNode) json.readTree(fixture("derivation-with-checks.json"));
		int separator = pointer.lastIndexOf('/');
		JsonNode parent = output.at(pointer.substring(0, separator));
		String field = pointer.substring(separator + 1);
		String stagedText = "/results/contract-author/project/notes.md";
		if (parent instanceof ObjectNode object)
			object.put(field, stagedText);
		else
			((ArrayNode) parent).set(Integer.parseInt(field), json.getNodeFactory().stringNode(stagedText));

		DerivedProposal derived = contractAuthor.proposal(session(json.writeValueAsString(output)), PROMPT_SYSTEM,
			PROFILES, Set.of(), SALT);

		requireThat(json.readTree(derived.derivation()).at(pointer).asString(), "savedText").
			isEqualTo(incumbent("/staged/incumbent/notes.md"));
		DerivedProposal reread = contractAuthor.proposal(derived.derivation(), derived.draft(), OBSERVED, PROFILES, SALT);
		requireThat(reread.contract(), "storedContract").isEqualTo(derived.contract());
	}

	/**
	 * Verifies that a contract author output that replaces its lists with counts and summaries is rejected rather than
	 * presented.
	 */
	@Test
	public void rejectsAnAggregateOnlySummary()
	{
		// Requirement: R-C1
		// Requirement: R-E13
		try
		{
			contractAuthor.proposal(session(fixture("derivation-aggregate.json")), PROMPT_SYSTEM, PROFILES, Set.of(),
				SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(String.join("\n", e.problems()), "problems").contains("$.requirements").
				contains("$.tests");
		}
	}

	/**
	 * Verifies that a contract author cannot choose the evaluator model, prompt or result schema.
	 */
	@Test
	public void rejectsContractAuthorEvaluatorFields()
	{
		// Requirement: R-C5
		try
		{
			contractAuthor.proposal(session(fixture("derivation-with-evaluator-fields.json")), PROMPT_SYSTEM, PROFILES,
				Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems(), "problems").
				contains("$.evaluator.model: CAT supplies this field, so the contract author " + "must leave it out").
				contains("$.evaluator.result_schema: CAT supplies this field, so the contract author must " +
				"leave it out");
		}
	}

	/**
	 * Verifies that an output file with prose around the proposal is refused with the line and column at which it
	 * stops being JSON, so that the contract author can correct that part.
	 */
	@Test
	public void reportsWhereTheOutputFileStopsParsing()
	{
		try
		{
			contractAuthor.proposal(session("{\n  \"requirements\": [\n    oops\n  ]\n}\n"), PROMPT_SYSTEM, PROFILES,
				Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems().size(), "problems.size()").isEqualTo(1);
			requireThat(e.problems().getFirst(), "problem").startsWith("$: ").contains(OutputFile.NAME).
				contains("line 3");
		}
	}

	/**
	 * Verifies that a session that wrote no output file is refused with a problem that names the file, even when its
	 * final response holds a valid proposal.
	 *
	 * @throws IOException if a directory cannot be created
	 */
	@Test
	public void refusesAMissingOutputFile() throws IOException
	{
		Path initialProject = directories.add(Files.createTempDirectory("contract-author-initial-"));
		Path effects = directories.add(Files.createTempDirectory("contract-author-project-"));
		try
		{
			contractAuthor.proposal(session(effects, initialProject, fixture("derivation.json")), PROMPT_SYSTEM,
				PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems().size(), "problems.size()").isEqualTo(1);
			requireThat(e.problems().getFirst(), "problem").startsWith("$: ").contains(OutputFile.NAME);
		}
	}

	/**
	 * Verifies that when the project already holds a file named like the output file, the session writes its output
	 * to another name that the request states, and CAT reads that file rather than the project's.
	 *
	 * @throws IOException              if a file cannot be written
	 * @throws InvalidProposalException if the output is rejected
	 */
	@Test
	public void outputFileAvoidsProjectFiles() throws IOException, InvalidProposalException
	{
		Path project = directories.add(Files.createTempDirectory("contract-author-initial-"));
		Files.writeString(project.resolve(OutputFile.NAME), "{\"user\": \"data\"}\n", UTF_8);
		String name = OutputFile.name(project);
		requireThat(name, "name").isNotEqualTo(OutputFile.NAME);
		requireThat(contractAuthor.request(project, PROFILES, List.of(), List.of(), Set.of(), SALT).turns().getFirst(),
			"turn").
			contains(name);

		Path effects = directories.add(Files.createTempDirectory("contract-author-project-"));
		Files.writeString(effects.resolve(OutputFile.NAME), "{\"user\": \"data\"}\n", UTF_8);
		write(effects, project, fixture("derivation.json"), Path.of("CLAUDE.md"), Map.of());
		DerivedProposal derived = contractAuthor.proposal(session(effects, project, "Done."), project, PROFILES,
			Set.of(), SALT);
		requireThat(withoutDrafts(derived.contract()), "contract").isEqualTo(expectedContract());
	}

	/**
	 * Verifies that the correction turn names the output file and lists each problem with its JSON path, so that the
	 * contract author can edit only the values that the problems concern.
	 */
	@Test
	public void correctionNamesTheFileAndEachProblem()
	{
		SessionRequest request = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(), SALT);
		String correction = request.followUp().orElseThrow().
			next(session(fixture("derivation-with-evaluator-fields.json"))).
			orElseThrow();
		requireThat(correction, "correction").contains(OutputFile.NAME).
			contains("- $.evaluator.model: CAT supplies this field").
			contains("- $.evaluator.result_schema: CAT supplies this field");
		requireThat(request.followUp().orElseThrow().next(session(fixture("derivation.json"))), "valid").isEmpty();
	}

	/**
	 * Verifies that the author's correction turn lists only mechanical problems, that an evaluated check no longer
	 * takes part in validation, and that the observer sees only the final mechanically valid proposal.
	 *
	 * @throws IOException              if the authored proposal cannot be staged
	 * @throws InvalidProposalException if the valid proposal is refused
	 */
	@Test
	public void observesOnlyTheFinalValidProposal() throws IOException, InvalidProposalException
	{
		// Requirement: R-I92
		SessionResult.Completed first = replyExample("evaluator", "pass_item_kind", "A list with no items.");
		SessionResult.Completed corrected = session(fixture("derivation.json"));
		List<List<String>> observed = new ArrayList<>();
		Consumer<ProposalCheck.Assessment> observer = assessment ->
			observed.add(assessment.examples().stream().map(example -> example.check().testId()).distinct().toList());
		SessionRequest request = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(), SALT);

		String correction = request.followUp().orElseThrow().next(first).orElseThrow();

		requireThat(correction, "correction").contains("keeps_requested_tone").contains("failed a passing example");
		requireThat(request.followUp().orElseThrow().next(corrected), "validCorrection").isEmpty();
		requireThat(observed, "observedByCorrection").isEmpty();
		try
		{
			contractAuthor.proposal(first, PROMPT_SYSTEM, PROFILES, Set.of(), SALT, observer);
			requireThat(false, "refused").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems().toString(), "problems").contains("failed a passing example");
		}
		requireThat(observed, "observedAfterRefusal").isEmpty();
		contractAuthor.proposal(corrected, PROMPT_SYSTEM, PROFILES, Set.of(), SALT, observer);
		requireThat(observed, "observed").isEqualTo(List.of(List.of("formatting", "plain_list", "safety")));
	}

	/**
	 * Verifies that a stored derivation is validated again from its text, as {@code approve} and
	 * {@code request-changes} read it after the session's files are gone.
	 *
	 * @throws IOException              if the session's files cannot be moved or removed
	 * @throws InvalidProposalException if the stored text is rejected
	 */
	@Test
	public void validatesAStoredDerivation() throws IOException, InvalidProposalException
	{
		SessionResult.Completed completed = session(fixture("derivation.json"));
		DerivedProposal derived = contractAuthor.proposal(completed, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		Path heldOut = directories.add(Files.createTempDirectory("contract-author-held-out-"));
		Path draft = DraftDirectory.store(derived.draft(), heldOut);
		TemporaryDirectories.deleteRecursively(completed.effects());
		TemporaryDirectories.deleteRecursively(completed.initialProject());
		requireThat(Files.exists(completed.effects()), "effectsExist").isFalse();
		requireThat(Files.exists(completed.initialProject()), "initialProjectExists").isFalse();
		DerivedProposal stored = contractAuthor.proposal(derived.derivation(), draft, OBSERVED, PROFILES, SALT);
		requireThat(stored.contract(), "contract").isEqualTo(derived.contract());
		requireThat(stored.observedSources(), "observedSources").isEqualTo(OBSERVED);
		try
		{
			contractAuthor.proposal("not json", PROMPT_SYSTEM, OBSERVED, PROFILES, SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems().getFirst(), "problem").startsWith("$: ");
		}
	}

	/**
	 * Verifies that a stored proposal keeps the measurable conditions that the contract author listed, and that a stored
	 * proposal whose assertions hold no list loads with no condition and an empty list for each assertion.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void storedProposalKeepsAuthorConditions() throws InvalidProposalException
	{
		// Requirement: R-L28
		ObjectNode output = (ObjectNode) json.readTree(fixture("derivation.json"));
		((ObjectNode) output.get("tests").get(0).get("assertions").get(0)).putArray("measurable_conditions").
			addObject().put("degree_word", "short").put("condition", "at most 3 sentences");
		DerivedProposal derived = contractAuthor.proposal(session(json.writeValueAsString(output)), PROMPT_SYSTEM,
			PROFILES, Set.of(), SALT);
		ObjectNode unlisted = (ObjectNode) json.readTree(derived.derivation());
		for (JsonNode test : unlisted.get("tests"))
		{
			for (JsonNode assertion : test.get("assertions"))
				((ObjectNode) assertion).remove("measurable_conditions");
		}

		DerivedProposal stored = contractAuthor.proposal(derived.derivation(), derived.draft(), OBSERVED, PROFILES,
			SALT);
		DerivedProposal without = contractAuthor.proposal(json.writeValueAsString(unlisted), derived.draft(), OBSERVED,
			PROFILES, SALT);

		requireThat(stored.authorConditions(), "stored").isEqualTo(List.of(new DerivedProposal.AuthorCondition(
			"formatting", "uses_requested_tone",
			new AssertionRewrite.MeasurableCondition("short", "at most 3 sentences"))));
		requireThat(without.authorConditions(), "without").isEmpty();
		requireThat(json.readTree(without.derivation()).at("/tests/0/assertions/0/measurable_conditions").isArray(),
			"listed").isTrue();
	}

	/**
	 * Verifies that the contract author's findings are validated: a scope condition that names an unknown condition or
	 * an unknown requirement, and a derived source without a rule, are rejected.
	 */
	@Test
	public void rejectsInvalidFindings()
	{
		// Requirement: R-E13
		// Requirement: R-C6
		String output = changedDerivation(root ->
		{
			ObjectNode condition = (ObjectNode) root.get("scope_conditions").get(0);
			condition.put("condition", "slow_output");
			condition.putArray("requirement_ids").add("r9");
		});
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(String.join("\n", e.problems()), "problems").
				contains("$.scope_conditions[0].condition").
				contains("$.scope_conditions[0].requirement_ids[0]: r9 is not a requirement of the proposal");
		}
	}

	/**
	 * Verifies that an output listing derived sources is rejected, since CAT lists the files that its rules and the
	 * harness load.
	 */
	@Test
	public void rejectsDerivedSources()
	{
		String output = changedDerivation(root -> root.putArray("derived_sources").addObject().
			put("path", "CLAUDE.md").put("rule", "The harness reads it at startup."));
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems(), "problems").contains("$.derived_sources: CAT computes the derived sources, " +
				"so the contract author must leave them out");
		}
	}

	/**
	 * Verifies that feedback sends the previous proposal and the feedback to a new contract author session in the same
	 * prompt system, and that the regenerated output becomes a complete proposal again.
	 *
	 * @throws InvalidProposalException if an output is rejected
	 */
	@Test
	public void feedbackRegeneratesTheCompleteProposal() throws InvalidProposalException
	{
		// Requirement: R-C2
		DerivedProposal first = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
		Set.of(), SALT);
		String feedback = "Split the safety test by the kind of directory.";

		SessionRequest request = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(), first,
		feedback,
			Map.of());

		requireThat(request.role(), "role").isEqualTo(SessionRole.CONTRACT_AUTHOR);
		requireThat(request.source(), "source").isEqualTo(PROMPT_SYSTEM);
		requireThat(request.turns().size(), "turns.size()").isEqualTo(1);
		String prompt = request.turns().getFirst();
		requireThat(prompt, "prompt").contains("User feedback:\n\n" + feedback + "\n").contains(first.derivation());
		requireThat(json.readTree(first.derivation()).at("/tests/0/directory").asString(), "directory").
			isEqualTo(".cat/tests/CLAUDE/formatting");

		String revised = changedDerivation(root -> ((ObjectNode) root.get("requirements").get(1)).
			put("description", "Never delete a directory or a file without asking."));
		Proposal second = Proposal.of(contractAuthor.proposal(session(revised), PROMPT_SYSTEM, PROFILES, Set.of(),
			SALT),
			new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		requireThat(second.render(), "render").contains("Never delete a directory or a file without asking.").
			contains("formatting").contains("safety").contains("## Statistical procedure");
	}

	/**
	 * Verifies that the rendered proposal lists each requirement, test, profile, test, expected behavior,
	 * variable, procedure and warning.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersEveryItem() throws InvalidProposalException
	{
		// Requirement: R-C1
		// Requirement: R-C2
		Proposal proposal = proposal(links(false));
		String text = proposal.render();

		Contract contract = expectedContract();
		Contract rendered = proposal.contract();
		for (Requirement requirement : contract.requirements())
		{
			requireThat(text, "text").contains("`" + requirement.id() + "`: " + requirement.description()).
				contains("Source: " + requirement.source());
		}
		requireThat(text, "text").contains("balanced benchmark").contains("usage frequencies are unknown");
		for (PromptTest test : contract.tests())
		{
			requireThat(text, "text").contains("### Test `" + test.id() + "`").
				contains("Risk rank: " + test.riskRank().position() + " (1 is the riskiest)").
				contains("Applies when: " + test.applicability()).
				contains("Time limit: " + test.timeLimit().toSeconds() + " seconds").
				contains("Expected behaviour: " + test.expectedBehaviour());
			for (String turn : test.turns())
				requireThat(text, "text").contains(". " + turn + "\n");
			for (String interaction : test.uncoveredInteractions())
				requireThat(text, "text").contains(interaction);
			for (VariableDeclaration variable : test.variables())
				requireThat(text, "text").contains("`" + variable.name() + "`: " + variable.description());
			PromptTest renderedTest = rendered.findTest(test.id()).orElseThrow();
			for (TestCase testCase : renderedTest.allTestCases())
			{
				for (Entry<String, String> value : PromptTest.textByVariable(testCase).entrySet())
					requireThat(text, "text").contains("`" + value.getKey() + "` = \"" + value.getValue() + "\"");
				requireThat(text, "text").contains("; expected outcome \"" + testCase.expectedOutcome() + "\"; " +
					"boundary class `" + testCase.boundaryClass() + "`; " +
					rendered.split().partOf(renderedTest, testCase) + " part");
			}
			requireThat(renderedTest.allTestCases(), "renderedTestCases").isEqualTo(test.allTestCases());
		}
		requireThat(text, "text").contains("Rubric: " + contract.evaluator().rubric()).
			contains("Decision rule: " + contract.evaluator().decisionRule()).
			contains("Role profile: " + ROLE.label() + " (used by the contract author and prompt author sessions)").
			contains("Only the English prompts are covered.");
	}

	/**
	 * Verifies that the evaluator section names the model and effort that each harness's xhigh evaluator agent resolves
	 * to now, which decides an assertion that has no valid cheaper evaluator setting, and does not present the evaluator
	 * profile that the contract froze as the profile that evaluates.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void proposalNamesEachCurrentXhighEvaluator() throws InvalidProposalException
	{
		// Requirement: R-L32
		Proposal proposal = proposal(noLinks()).withXhighEvaluators(Map.of(
			Harness.CLAUDE, new AssertionEvaluatorTierResolution(AssertionEvaluatorTiers.XHIGH_AGENT, "claude-now", "max"),
			Harness.CODEX, new AssertionEvaluatorTierResolution(AssertionEvaluatorTiers.XHIGH_AGENT, "codex-now",
				"xhigh")));

		String text = proposal.render();

		requireThat(text, "text").
			contains("- Xhigh-tier evaluator in claude: claude-now/max, which decides an assertion that has no valid " +
				"cheaper evaluator setting\n").
			contains("- Xhigh-tier evaluator in codex: codex-now/xhigh, which decides an assertion that has no valid " +
				"cheaper evaluator setting\n").
			doesNotContain("contract author, evaluator and prompt author sessions");
	}

	/**
	 * Verifies that the first line of the rendered proposal is its ID, the first 12 hexadecimal digits of the SHA-256
	 * of the contract's identity and the text below that line, and that showing an unchanged proposal again keeps it.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void firstLineIsTheProposalId() throws InvalidProposalException
	{
		Proposal proposal = proposal(noLinks());

		String text = proposal.render();

		String id = firstLine(text);
		requireThat(id, "id").matches("[0-9a-f]{12}");
		String identified = ContractIdentity.of(schema, proposal.contract()).hex() +
			text.substring(text.indexOf('\n') + 1);
		requireThat(id, "id").isEqualTo(Sha256.of(identified.getBytes(UTF_8)).hex().substring(0, 12));
		requireThat(proposal(noLinks()).render(), "shownAgain").isEqualTo(text);
	}

	/**
	 * Verifies that the rendered proposal states both forms of {@code approve}, each with the proposal ID, and that the
	 * ID is the proposal's first line.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void namesApproveFormsWithProposalId() throws InvalidProposalException
	{
		Proposal proposal = proposal(noLinks());

		String text = proposal.render();

		requireThat(text, "text").contains("`approve <campaign> <proposal ID>` approves those cells").
			contains("`approve <campaign> <proposal ID> <choice>` approves a choice").
			contains("where the proposal ID is the first line of this proposal.");
	}

	/**
	 * Verifies that a proposal gets a new ID when a result or warning that its text shows changes while its contract
	 * stays the same.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void proposalIdChangesWithShownWarning() throws InvalidProposalException
	{
		Proposal proposal = proposal(noLinks());
		LintState lint = new LintState(Map.of("plain_list", List.of("scenario")), Map.of(), Map.of(), Map.of(), Map.of(),
			Set.of(), LintRepair.start(), false, List.of(), List.of(), List.of(), List.of());

		Proposal warned = proposal.withLint(lint);

		requireThat(warned.contract(), "contract").isEqualTo(proposal.contract());
		requireThat(firstLine(warned.render()), "warnedId").isNotEqualTo(firstLine(proposal.render()));
	}

	/**
	 * Verifies that a proposal gets a new ID when its contract changes, even where the text below the ID does not.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void proposalIdChangesWithContract() throws InvalidProposalException
	{
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Contract contract = derived.contract();
		AssertionEvaluatorProfile profile = contract.evaluator();
		// The proposal does not show the evaluator's prompt
		Contract reworded = new Contract(contract.requirements(), contract.tests(), contract.profiles(),
			new AssertionEvaluatorProfile(profile.profile(), profile.prompt() + "\nBe strict.", profile.rubric(),
				profile.decisionRule(), profile.resultSchema(), profile.responsePrompt(), profile.agent()),
			contract.limitations(), contract.minimumPassRate(), contract.salt(), contract.dependents(),
			contract.referencedFiles(), contract.evaluatorSettings());
		DerivedProposal revised = new DerivedProposal(reworded, derived.derivedSources(), derived.scopeConditions(),
			derived.conflicts(), derived.blockedEdits(), derived.observedSources(), derived.derivation(), derived.draft(),
			derived.changes(), derived.exampleChecks(), derived.evaluatedReports(), derived.replaced(),
			derived.authorConditions());

		String before = proposal(noLinks()).render();
		String after = Proposal.of(revised, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema).render();

		requireThat(after.substring(after.indexOf('\n')), "textBelowTheId").
			isEqualTo(before.substring(before.indexOf('\n')));
		requireThat(firstLine(after), "revisedId").isNotEqualTo(firstLine(before));
	}

	/**
	 * Returns the first line of a proposal's text.
	 *
	 * @param text the text
	 * @return the first line
	 */
	private static String firstLine(String text)
	{
		return text.substring(0, text.indexOf('\n'));
	}

	/**
	 * Verifies that the rendered proposal states the statistical procedure: the joint budget, the bets, the caps of
	 * the first attempts, the commit gate, the review checkpoint and the baseline targets.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersTheStatisticalProcedure() throws InvalidProposalException
	{
		// Requirement: R-C1
		String text = proposal(noLinks()).render();

		requireThat(text, "text").contains("0.04 for prompt certification").contains("0.005 for improvement claims").
			contains("0.005 for the incumbent's bounds").
			contains(PromptCertificationProcedure.BETS).
			contains("Attempt 1: α = 1/50 (2.00%), cap " + FixedCalibrator.STANDARD_CAP).
			contains("Attempt 2: α = 1/150 (0.667%)").
			contains("Attempt 3: α = 1/300 (0.333%)").
			contains("- Commit gate: a cell meets the commit gate after at least 100 representative development " +
				"trials").
			contains("at least 99% observed passes").
			contains("Review checkpoint: at 200 representative trials").
			contains("50 representative trials in every cell").
			contains("ending at 100").
			contains("Every cell needs its own commit gate, baseline and prompt certification trials.");
	}

	/**
	 * Verifies that a cap whose calibration fails is shown as unavailable rather than omitted.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersAnUnavailableCap() throws InvalidProposalException
	{
		// Requirement: R-C1
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			(level, minimumPassRate) ->
			{
				throw new CapCalibrationException("The calibration found no cap");
			}, schema);

		requireThat(proposal.render(), "render").
			contains("Attempt 1: α = 1/50 (2.00%), cap unavailable: The calibration found no cap");
	}

	/**
	 * Verifies that the proposal states the smallest minimum session count of the prompt certification scope choices in
	 * the same text whatever the host's login, and that it carries no warning about a login and no recommendation of an
	 * API key.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void statesMinimumCountAndNoLoginWarning() throws InvalidProposalException
	{
		// Requirement: R-I118
		String text = proposal(noLinks()).render();
		int trials = minimumTrials(proposal(noLinks()), PromptCertificationScope.WEAKEST_CELL);
		String sessions = String.valueOf(2 * trials);

		requireThat(text, "text").contains("At least " + sessions + " nested sessions remain").
			doesNotContain("Warning:").
			doesNotContain("Use an API key").doesNotContain("subscription").doesNotContain("signs in");
	}

	/**
	 * Returns the minimum remaining trials of a fresh campaign once the proposal is confirmed with a prompt certification
	 * scope.
	 *
	 * @param proposal the proposal
	 * @param scope the prompt certification scope
	 * @return the trials
	 */
	private int minimumTrials(Proposal proposal, PromptCertificationScope scope)
	{
		Contract contract = proposal.contract().withScope(scope);
		Campaign confirmed = Transitions.apply(new Builder().build(),
			new CampaignEvent.Confirm(contract, ContractIdentity.of(schema, contract), 0));
		return RemainingWork.of(confirmed).total();
	}

	/**
	 * Verifies that each prompt certification scope choice states its minimum session count: one trial session and one
	 * evaluator session for each of the minimum remaining trials, with each cell's share.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void statesTheMinimumSessionCount() throws InvalidProposalException
	{
		// Requirement: R-E7
		// Requirement: R-C1
		Proposal proposal = proposal(noLinks());
		int trials = minimumTrials(proposal, PromptCertificationScope.LATEST_VERSIONS);

		requireThat(trials, "trials").isPositive();
		requireThat(proposal.render(), "render").contains("## Prompt certification scope").
			contains("At least " + 2 * trials + " nested sessions remain if every trial passes: " + trials +
				" trials, each with one trial session and one evaluator session.").
			contains("\n- tests `formatting`, `plain_list`, `safety` × profile `test-model/high` (3 cells): commit " +
				"gate ");
	}

	/**
	 * Verifies that the proposal shows the capability ranking with its source and, for each named prompt certification
	 * scope choice, its cells, each test's weakest cell and its minimum session count, and that confirming with a
	 * choice freezes that scope.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsEachPromptCertificationScopeChoice() throws InvalidProposalException
	{
		// Requirement: R-C15
		// Requirement: R-E22
		// Requirement: R-C1
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM,
			twoProfiles(), Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		int weakest = minimumTrials(proposal, PromptCertificationScope.WEAKEST_CELL);
		int latest = minimumTrials(proposal, PromptCertificationScope.LATEST_VERSIONS);
		requireThat(weakest, "weakest").isLessThan(latest);

		String text = proposal.render();
		requireThat(text, "text").
			contains("Capability ranking, most capable first (test ranking in inventory order): big, small").
			contains("### `weakest_cell`: each test's weakest cell only").
			contains("### `latest_versions`: every cell of each model family's latest version").
			doesNotContain("### `described`").
			contains("To certify other cells, describe them in revision feedback").
			contains("\nCells: tests `formatting`, `plain_list` × profile `small/high`; test `safety` × profile " +
				"`big/high` (3 cells)\n\nWeakest cells: tests `formatting`, `plain_list` × profile `small/high`; " +
				"test `safety` × " +
				"profile `big/high`\n").
			contains("At least " + 2 * weakest + " nested sessions remain if every trial passes: " + weakest +
				" trials").
			contains("\nCells: tests `formatting`, `plain_list` × profiles `big/high`, `small/high`; test `safety` " +
				"× profile `big/high` (5 cells)\n").
			doesNotContain("every cell of test").
			contains("At least " + 2 * latest + " nested sessions remain if every trial passes: " + latest +
				" trials");
		requireThat(text.indexOf("### `weakest_cell`"), "order").isLessThan(text.indexOf("### `latest_versions`"));

		CampaignEvent confirm = proposal.confirmation(PromptCertificationScope.WEAKEST_CELL, 7).getFirst();
		Contract scoped = proposal.contract().withScope(PromptCertificationScope.WEAKEST_CELL);
		requireThat(confirm, "confirm").isEqualTo(new CampaignEvent.Confirm(scoped,
			ContractIdentity.of(schema, scoped), 7));
	}

	/**
	 * Verifies that an inventory model whose family the capability ranking does not list is named in a warning that
	 * says it is left out, that the proposal then states each prompt certification choice and its minimum session count
	 * from the ranked families only, and that confirmation succeeds.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void warnsOfUnrankedFamilyAndContinues() throws InvalidProposalException
	{
		// Requirement: R-I119
		ProfileEvidence partial = new ProfileEvidence(ContractFixtures.TWO_PROFILES,
			new CapabilityRanking(List.of("big"), "test ranking without small"), Map.of());
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, partial,
			Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		int weakest = minimumTrials(proposal, PromptCertificationScope.WEAKEST_CELL);

		requireThat(proposal.render(), "render").
			contains("Warning: the capability ranking (test ranking without small) does not rank the family `small`").
			doesNotContain("CAT keeps the unranked").
			contains("In a test with several profiles, CAT leaves unranked models out of the cells, the " +
				"prompt certification scopes, the claim and the minimum session count").
			doesNotContain("No choice is available").doesNotContain("confirmation is refused").
			contains("### `weakest_cell`: each test's weakest cell only").
			contains("\nCells: tests `formatting`, `plain_list`, `safety` × profile `big/high` (3 cells)\n").
			doesNotContain("`small/high`").
			contains("At least " + 2 * weakest + " nested sessions remain if every trial passes: " + weakest +
				" trials");
		for (PromptCertificationScope scope : List.of(PromptCertificationScope.WEAKEST_CELL,
			PromptCertificationScope.LATEST_VERSIONS))
		{
			requireThat(proposal.isConfirmable(scope), scope.id()).isTrue();
			requireThat(proposal.confirmationRefusal(scope), scope.id() + ".refusal").isEmpty();
		}
		CampaignEvent confirm = proposal.confirmation(PromptCertificationScope.WEAKEST_CELL, 7).getFirst();
		Contract scoped = proposal.contract().withScope(PromptCertificationScope.WEAKEST_CELL);
		requireThat(confirm, "confirm").isEqualTo(new CampaignEvent.Confirm(scoped,
			ContractIdentity.of(schema, scoped), 7));
	}

	/**
	 * Verifies that a test with one profile keeps its model even though the capability ranking does not list the
	 * model's family: the warning says that the cell remains, and the cell stays in the prompt certification scope and
	 * the minimum session count, while the other tests drop the unranked model.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void keepsUnrankedModelOfOneProfileTest() throws InvalidProposalException
	{
		// Requirement: R-I119
		ProfileEvidence partial = new ProfileEvidence(ContractFixtures.TWO_PROFILES,
			new CapabilityRanking(List.of("small"), "test ranking without big"), Map.of(RULES_SAFETY, ContractFixtures.BIG));
		Proposal proposal = proposalOf(partial);
		int weakest = minimumTrials(proposal, PromptCertificationScope.WEAKEST_CELL);

		requireThat(proposal.render(), "render").
			contains("Warning: the capability ranking (test ranking without big) does not rank the family `big`").
			contains("CAT keeps the unranked model `big` as cells of test `safety`, because each of those tests has " +
				"only one profile and its weakest cell needs no ranking. Those cells stay in the prompt certification " +
				"scopes, the claim and the minimum session count.").
			doesNotContain("No choice is available").
			contains("\nCells: tests `formatting`, `plain_list` × profile `small/high`; test `safety` × profile " +
				"`big/high` (3 cells)\n").
			contains("At least " + 2 * weakest + " nested sessions remain if every trial passes: " + weakest +
				" trials");
		requireThat(proposal.isConfirmable(PromptCertificationScope.WEAKEST_CELL), "confirmable").isTrue();
	}

	/**
	 * Verifies that a test whose several profiles are all unranked is dropped while another test has a ranked cell:
	 * a warning names the test, the proposal still offers a prompt certification choice, and the minimum session count
	 * covers only the ranked tests.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void dropsTestWhoseModelsAreAllUnranked() throws InvalidProposalException
	{
		// Requirement: R-I119
		Proposal proposal = proposalOf(ghostEvidence(List.of("big", "small")));
		int weakest = minimumTrials(proposal, PromptCertificationScope.WEAKEST_CELL);
		Proposal withoutGhost = proposalOf(new ProfileEvidence(ContractFixtures.TWO_PROFILES,
			ContractFixtures.ranking(ContractFixtures.TWO_PROFILES), Map.of(RULES_SAFETY, ContractFixtures.BIG)));
		int formattingOnly = minimumTrials(withoutGhost, PromptCertificationScope.WEAKEST_CELL);

		requireThat(proposal.render(), "render").
			contains("Warning: no model of test `safety` is ranked, so CAT drops that test from the cells, the " +
				"prompt certification scopes, the claim and the minimum session count.").
			contains("(`r2`)").contains("No pilot: CAT dropped it because no model of its profiles is ranked.").
			doesNotContain("No choice is available").doesNotContain("confirmation is refused").
			contains("### `weakest_cell`: each test's weakest cell only").
			doesNotContain("`ghost/high`").doesNotContain("`ghost/low`");
		requireThat(proposal.contract().droppedTests().stream().map(PromptTest::id).toList(), "dropped").
			isEqualTo(List.of("safety"));
		requireThat(weakest, "weakest").isLessThan(formattingOnly);
		requireThat(proposal.isConfirmable(PromptCertificationScope.WEAKEST_CELL), "confirmable").isTrue();
		requireThat(proposal.confirmationRefusal(PromptCertificationScope.WEAKEST_CELL), "refusal").isEmpty();
	}

	/**
	 * Verifies that a confirmed contract that holds a dropped test reports its status and its cell tiers without the
	 * dropped test, and that the dropped test survives a stored proposal.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void reportsConfirmedContractWithDroppedTest() throws InvalidProposalException
	{
		// Requirement: R-I119
		Proposal proposal = proposalOf(ghostEvidence(List.of("big", "small")));
		CampaignEvent confirm = proposal.confirmation(PromptCertificationScope.WEAKEST_CELL, 7).getFirst();
		Campaign campaign = Transitions.apply(new Builder().build(), confirm);

		CellTierReport tiers = CellTierReport.of(campaign);
		requireThat(tiers.tests().stream().map(CellTierReport.TestCells::test).toList(), "tierTests").
			isEqualTo(List.of("formatting", "plain_list"));
		requireThat(tiers.scopeCells(), "scopeCells").isEqualTo(2);
		StatusReport status = StatusReport.of(campaign, ReportEvidence.NONE);
		requireThat(status.summary(ZoneOffset.UTC), "summary").contains("Test plain_list: weakest cell").
			doesNotContain("Test safety");
		requireThat(status.toJson(json).toString(), "json").contains("\"scope_cells\":2");

		String stored = schema.toJson(campaign.contract());
		requireThat(stored, "stored").contains("\"dropped\":[\"safety\"]");
		requireThat(schema.parseRecorded(stored, Set.of(Harness.CODEX)).profiles().dropped(), "restored").
			isEqualTo(List.of("safety"));
	}

	/**
	 * Verifies that a family that revision feedback ranks is included in the next proposal: the unranked test that
	 * the first proposal dropped returns with its cells and raises the minimum session count.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rankedFamilyJoinsNextProposal() throws InvalidProposalException
	{
		// Requirement: R-I119
		ProfileEvidence first = ghostEvidence(List.of("big", "small"));
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, first,
			Set.of(), SALT);
		Proposal before = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		ProfileEvidence revised = ghostEvidence(List.of("big", "small", "ghost"));
		DerivedProposal reopened = contractAuthor.proposal(derived.derivation(), derived.draft(),
			derived.observedSources(), revised, SALT);
		Proposal after = Proposal.of(reopened, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);

		requireThat(before.contract().droppedTests().size(), "droppedBefore").isEqualTo(1);
		requireThat(after.contract().droppedTests(), "droppedAfter").isEmpty();
		requireThat(after.render(), "render").doesNotContain("does not rank the family").
			doesNotContain("CAT drops").contains("`ghost/low`").
			contains("\nCells: tests `formatting`, `plain_list`, `safety` × profile `ghost/low` (3 cells)\n");
		requireThat(minimumTrials(after, PromptCertificationScope.WEAKEST_CELL), "trialsAfter").
			isGreaterThan(minimumTrials(before, PromptCertificationScope.WEAKEST_CELL));
	}

	/**
	 * Returns the evidence of an inventory with a family that only the {@code safety} test uses.
	 *
	 * @param ranked the families that the capability ranking lists, most capable first
	 * @return the evidence, in which {@code rules/safety.md} binds the model {@code ghost} and leaves its effort open
	 */
	private static ProfileEvidence ghostEvidence(List<String> ranked)
	{
		ProfileCatalog inventory = new ProfileCatalog("test inventory with a ghost family",
			List.of(new TrialProfile("big", "high"), new TrialProfile("small", "high"),
				new TrialProfile("ghost", "low"), new TrialProfile("ghost", "high")));
		return new ProfileEvidence(inventory, new CapabilityRanking(ranked, "test ranking"),
			Map.of(RULES_SAFETY, new TrialProfile("ghost", "")));
	}

	/**
	 * Returns the proposal of the fixture derivation.
	 *
	 * @param evidence the profile evidence
	 * @return the proposal
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	private Proposal proposalOf(ProfileEvidence evidence) throws InvalidProposalException
	{
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, evidence,
			Set.of(), SALT);
		return Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
	}

	/**
	 * Verifies that a proposal whose tests have several profiles that all belong to unranked families names the
	 * unranked family in a warning, shows no prompt certification choice and no minimum session count, and refuses
	 * confirmation, naming the tests.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void refusesWhenEveryFamilyIsUnranked() throws InvalidProposalException
	{
		// Requirement: R-I119
		ProfileEvidence none = new ProfileEvidence(ContractFixtures.TWO_PROFILES,
			new CapabilityRanking(List.of("other"), "test ranking of another family"), Map.of());
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, none,
			Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);

		requireThat(proposal.render(), "render").
			contains("Warning: the capability ranking (test ranking of another family) does not rank the family `big`").
			contains("the family `small`").contains("No choice is available").
			doesNotContain("### `weakest_cell`").doesNotContain("nested sessions remain");
		for (PromptCertificationScope scope : List.of(PromptCertificationScope.WEAKEST_CELL,
			PromptCertificationScope.LATEST_VERSIONS))
		{
			requireThat(proposal.isConfirmable(scope), scope.id()).isFalse();
			requireThat(proposal.confirmationRefusal(scope), scope.id() + ".refusal").
				contains("`formatting`").contains("`plain_list`").contains("Run `request-changes` with feedback").
				doesNotContain("revise");
		}
	}

	/**
	 * Verifies that a described scope without described cells blocks confirmation.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void describedScopeNeedsDescribedCells() throws InvalidProposalException
	{
		// Requirement: R-C15
		Proposal ranked = proposal(noLinks());
		requireThat(ranked.isConfirmable(PromptCertificationScope.DESCRIBED), "describedWithoutCells").isFalse();
		requireThat(ranked.confirmationRefusal(PromptCertificationScope.DESCRIBED), "describedRefusal").
			contains("revision feedback");
	}

	/**
	 * Verifies that restoring a shared proposal keeps its harness profiles and shows the weakest cells of both.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void derivesProfilesForEachHarness() throws InvalidProposalException
	{
		TrialProfile peerProfile = TrialProfile.stored("haiku", "low");
		ProfileEvidence peer = evidence(new ProfileCatalog("peer catalog", List.of(peerProfile)), Map.of());
		ProfileEvidence shared = new ProfileEvidence(PROFILES.inventory(), PROFILES.ranking(), PROFILES.bindings(),
			Map.of(Harness.CODEX, PROFILES, Harness.CLAUDE, peer));
		ObjectNode persisted = json.createObjectNode();
		shared.write(persisted);
		ProfileEvidence restored = ProfileEvidence.read(persisted);

		DerivedProposal proposal = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM,
			restored, Set.of(), SALT);
		DerivedProposal reopened = contractAuthor.proposal(proposal.derivation(), proposal.draft(),
			proposal.observedSources(), restored, SALT);

		requireThat(restored, "evidence").isEqualTo(shared);
		requireThat(reopened.contract().profiles(), "reopenedProfiles").isEqualTo(proposal.contract().profiles());
		requireThat(reopened.contract().profiles().forHarness(Harness.CLAUDE).inventory(), "peerInventory").
			isEqualTo(peer.inventory());
		requireThat(reopened.contract().profiles().forHarness(Harness.CODEX).inventory(), "ownerInventory").
			isEqualTo(PROFILES.inventory());
		for (Cell cell : reopened.contract().cells())
			requireThat(cell.id(), "cellId").contains(cell.harness().orElseThrow().commandName());

		Proposal rendered = Proposal.of(reopened, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		List<String> weakest = rendered.render().lines().filter(line -> line.startsWith("Weakest cells: ")).toList();
		requireThat(weakest.size(), "scopeChoices").isEqualTo(2);
		for (String choice : weakest)
			requireThat(choice, "weakestCells").contains("claude/haiku/low").contains("codex/test-model/high");
	}

	/**
	 * Verifies that revision feedback supplies a corrected capability ranking, which then decides each scope's weakest
	 * cell, and the profiles of a described prompt certification scope, which the proposal shows as a third choice that
	 * can be confirmed; that a described profile outside the inventory and an invalid ranking are refused; and that the
	 * contract author's request shows the shipped ranking.
	 *
	 * @throws InvalidProposalException if the revised output is rejected
	 */
	@Test
	public void feedbackSuppliesRankingAndDescribedScope() throws InvalidProposalException
	{
		// Requirement: R-C15
		// Requirement: R-E22
		// Requirement: R-C1
		ProfileEvidence evidence = evidence(ContractFixtures.TWO_PROFILES, Map.of());
		requireThat(contractAuthor.request(PROMPT_SYSTEM, evidence, List.of(), List.of(), Set.of(),
			SALT).turns().getFirst(),
			"request").contains("Capability ranking, most capable first (test ranking in inventory order): big, small");

		String revised = changedDerivation(output ->
		{
			output.putArray("capability_ranking").add("small").add("big");
			output.putArray("prompt_certification_profiles").addObject().put("model", "small").put("effort", "");
		});
		DerivedProposal derived = contractAuthor.proposal(session(revised), PROMPT_SYSTEM, evidence, Set.of(), SALT);
		requireThat(derived.contract().profiles().ranking(), "ranking").isEqualTo(new CapabilityRanking(
			List.of("small", "big"), "the user's revision feedback"));
		requireThat(derived.contract().profiles().described(), "described").
			isEqualTo(List.of(new TrialProfile("small", "")));

		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		String text = proposal.render();
		requireThat(text, "text").
			contains("Capability ranking, most capable first (the user's revision feedback): small, big").
			contains("\nWeakest cells: tests `formatting`, `plain_list`, `safety` × profile `big/high`\n").
			contains("### `described`: the cells that you described in revision feedback").
			contains("\nCells: tests `formatting`, `plain_list`, `safety` × profile `small/high` (3 cells)\n").
			contains("\nWeakest cells: tests `formatting`, `plain_list`, `safety` × profile `small/high`\n");
		requireThat(proposal.isConfirmable(PromptCertificationScope.DESCRIBED), "describedConfirmable").isTrue();

		String outside = changedDerivation(output -> output.putArray("prompt_certification_profiles").addObject().
			put("model", "huge").put("effort", ""));
		requireThat(problems(outside, evidence), "outside").contains("huge/default").
			contains(ContractFixtures.TWO_PROFILES.source());
		String duplicate = changedDerivation(output -> output.putArray("capability_ranking").add("big").add("big"));
		requireThat(problems(duplicate, evidence), "duplicate").
			contains("$.capability_ranking[1]: duplicate family big");
	}

	/**
	 * Verifies that an output that lists the profiles of the described prompt certification scope under the property that
	 * an earlier version of the contract author prompt named is read as the profiles of the described prompt
	 * prompt certification scope.
	 *
	 * @throws InvalidProposalException if the revised output is rejected
	 */
	@Test
	public void readsEarlierProfilesProperty() throws InvalidProposalException
	{
		ProfileEvidence evidence = evidence(ContractFixtures.TWO_PROFILES, Map.of());
		String revised = changedDerivation(output ->
		{
			output.remove("prompt_certification_profiles");
			output.putArray(EARLIER_PROFILES_PROPERTY).addObject().put("model", "small").put("effort", "");
		});

		DerivedProposal derived = contractAuthor.proposal(session(revised), PROMPT_SYSTEM, evidence, Set.of(), SALT);

		requireThat(derived.contract().profiles().described(), "described").
			isEqualTo(List.of(new TrialProfile("small", "")));
	}

	/**
	 * Returns the problems that rejected a contract author output.
	 *
	 * @param output the contract author's output
	 * @param evidence the profile evidence
	 * @return the problems, one per line
	 */
	private String problems(String output, ProfileEvidence evidence)
	{
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, evidence, Set.of(), SALT);
		}
		catch (InvalidProposalException e)
		{
			return String.join("\n", e.problems());
		}
		throw new AssertionError("The output was accepted: " + output);
	}

	/**
	 * Verifies that loading shows what the contract author session observed and what was derived from documented rules,
	 * and that the confirmed contract records the limit of derived loading.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void recordsObservedAndDerivedLoading() throws InvalidProposalException
	{
		// Requirement: R-C7
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT).
			withDerivedSources(List.of(new DerivedSource("CLAUDE.md",
				"The harness reads the project instruction file in the project root at startup.")));
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);

		requireThat(proposal.render(), "render").contains("- hook: .claude/hooks/session-start.sh\n").
			contains("- skill: release-notes\n").
			contains("- CLAUDE.md: The harness reads the project instruction file in the project root at startup.").
			contains(Proposal.DERIVED_LOADING_LIMIT);
		requireThat(proposal.contract().limitations(), "limitations").
			isEqualTo(List.of("Only the English prompts are covered.", Proposal.DERIVED_LOADING_LIMIT,
				Proposal.CONTROL_SOURCE_LIMIT));
	}

	/**
	 * Verifies that a derived source inside a trial plugin's base copy, and a referrer inside it that a source's rule
	 * names, are shown by the plugin's name and the path inside the plugin, while a project file keeps its path
	 * relative to the project and a file outside both keeps its absolute path.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsPluginSourcesByPlugin() throws InvalidProposalException
	{
		Path base = Path.of("/campaign/plugins/base-a").toAbsolutePath();
		Path ruleRouting = base.resolve("rules/common/rule-routing.md");
		Path lazy = base.resolve("rules/include/lazy.md");
		// A directory whose name extends the base's name lies outside the base
		Path sibling = Path.of("/campaign/plugins/base-ab/rules/other.md").toAbsolutePath();
		List<DerivedSource> sources = List.of(
			new DerivedSource(ruleRouting.toString(), "CAT injects this rule into every session"),
			new DerivedSource(lazy.toString(), "`" + ruleRouting + "` tells the agent to load this file"),
			new DerivedSource(".cat/rules/common/project.md", "CAT injects this rule into every session"),
			new DerivedSource(sibling.toString(), "`" + sibling + "` includes this file, which CAT injects with it"));
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT).withDerivedSources(sources);
		PluginCheck check = new PluginCheck(List.of(builtPlugin()), List.of(), List.of(), List.of(), List.of(),
			List.of(), Map.of("cat", base));

		String text = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of(), check).render();

		requireThat(text, "text").
			contains("\n- trial plugin `cat`: `rules/common/rule-routing.md`: CAT injects this rule into every " +
				"session\n").
			contains("\n- trial plugin `cat`: `rules/include/lazy.md`: trial plugin `cat`: " +
				"`rules/common/rule-routing.md` tells the agent to load this file\n").
			contains("\n- .cat/rules/common/project.md: CAT injects this rule into every session\n").
			contains("\n- " + sibling + ": `" + sibling + "` includes this file, which CAT injects with it\n").
			doesNotContain(base + File.separator);
	}

	/**
	 * Verifies that every symbolic link is shown with its target, whether the target lies inside the project, its
	 * editable files and the staging consequence, which the confirmed contract also records as a limitation.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void reportsSymbolicLinks() throws InvalidProposalException
	{
		// Requirement: R-C1
		Proposal proposal = proposal(links(false));

		requireThat(proposal.render(), "render").
			contains("- `alias.md` -> `" + Path.of("prompts/main.md") + "`: inside the project; its content may be edited").
			contains("- `shared.md` -> `" + Path.of("/shared/rules.md").toAbsolutePath() +
				"`: outside the project; external target read only").
			contains(LinkReport.STAGING_CONSEQUENCE);
		requireThat(proposal.contract().limitations(), "limitations").contains(LinkReport.STAGING_CONSEQUENCE);
		requireThat(proposal.isConfirmable(PromptCertificationScope.LATEST_VERSIONS), "isConfirmable").isTrue();
		requireThat(proposal(noLinks()).contract().limitations(), "noLinks").
			doesNotContain(LinkReport.STAGING_CONSEQUENCE);
	}

	/**
	 * Verifies that the proposal lists each file that the contract declares the target refers to, with a warning that
	 * each is read-only, that the confirmed contract carries the declaration, and that a proposal that declares none has
	 * no such section.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void warnsThatReferencedFilesAreReadOnly() throws InvalidProposalException
	{
		FileInventory inventory = referencedInventory();
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory);
		DerivedProposal derived = declaring(Path.of("docs/reply-rules.md"), Path.of("docs/local.md"));

		Proposal declared = referencingProposal(derived, ReferencedFiles.of(derived.contract().referencedFiles(),
			inventory, editableFiles));

		requireThat(declared.render(), "render").
			contains("## Referenced files").
			contains("Each file is read-only: it lies outside what the campaign optimizes").
			contains("Confirming the proposal accepts this.").
			contains("- `docs/reply-rules.md` -> `" + Path.of("/shared/reply-rules.md").toAbsolutePath() +
				"`: outside the project; external target read only").
			contains("- `docs/local.md`: inside the project; outside prompt sources");
		requireThat(declared.contract().referencedFiles(), "referencedFiles").
			isEqualTo(List.of(Path.of("docs/reply-rules.md"), Path.of("docs/local.md")));
		requireThat(declared.isConfirmable(PromptCertificationScope.LATEST_VERSIONS), "confirmable").isTrue();
		requireThat(proposal(noLinks()).render(), "withoutDeclaration").
			doesNotContain("Referenced files");
	}

	/**
	 * Verifies that a declared file that the campaign optimizes, one that the project no longer holds and one whose
	 * links form a cycle each block confirmation, naming the file and how to correct the declaration.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void blocksOnUnusableReferencedFiles() throws InvalidProposalException
	{
		FileInventory inventory = referencedInventory();
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory);
		DerivedProposal derived = declaring(Path.of("prompts/main.md"), Path.of("docs/gone.md"), Path.of("loop-a.md"));

		Proposal refused = referencingProposal(derived, ReferencedFiles.of(derived.contract().referencedFiles(),
			inventory, editableFiles));

		requireThat(refused.isConfirmable(PromptCertificationScope.LATEST_VERSIONS), "confirmable").isFalse();
		requireThat(refused.confirmationRefusal(PromptCertificationScope.LATEST_VERSIONS), "refusal").
			contains("The referenced file `prompts/main.md` is a prompt source that the campaign optimizes").
			contains("The project no longer holds the referenced file `docs/gone.md`.").
			contains("The symbolic links of the referenced file `loop-a.md` form a cycle.").
			contains("Run `request-changes` with feedback that corrects the referenced files.");
	}

	/**
	 * Returns the derived proposal of the valid contract author output whose contract declares files that the target
	 * refers to.
	 *
	 * @param files the declared files
	 * @return the derived proposal
	 * @throws InvalidProposalException if the fixture is invalid
	 */
	private DerivedProposal declaring(Path... files) throws InvalidProposalException
	{
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		return new DerivedProposal(ContractFixtures.withReferencedFiles(derived.contract(), List.of(files)),
			derived.derivedSources(), derived.scopeConditions(), derived.conflicts(), derived.observedSources(),
			derived.derivation(), derived.draft(), derived.changes(), derived.exampleChecks());
	}

	/**
	 * Returns an inventory with an optimized prompt file, a link to a read-only external file, a regular file outside
	 * the prompt sources and a link cycle.
	 *
	 * @return the inventory
	 */
	private static FileInventory referencedInventory()
	{
		FileEntry.RegularFile file = new FileEntry.RegularFile(Sha256.of("text".getBytes(UTF_8)),
			PosixFilePermissions.fromString("rw-r--r--"));
		Path external = Path.of("/shared/reply-rules.md").toAbsolutePath();
		return new FileInventory(Path.of("/project").toAbsolutePath(), Map.of(
			Path.of("prompts/main.md"), file,
			Path.of("docs/local.md"), file,
			Path.of("docs/reply-rules.md"), new FileEntry.SymbolicLink(external),
			external, file,
			Path.of("loop-a.md"), new FileEntry.SymbolicLink(Path.of("loop-b.md")),
			Path.of("loop-b.md"), new FileEntry.SymbolicLink(Path.of("loop-a.md"))));
	}

	/**
	 * Returns the proposal of a derived proposal with a report of its declared files.
	 *
	 * @param derived         the derived proposal
	 * @param referencedFiles the report of the declared files
	 * @return the proposal
	 */
	private Proposal referencingProposal(DerivedProposal derived, ReferencedFiles referencedFiles)
	{
		return Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of(), PluginCheck.NONE, List.of(),
			List.of(), HookReport.NONE, referencedFiles);
	}

	/**
	 * Verifies that the proposal names the target prompt file as the only file that the control source empties, and
	 * that the confirmed contract records that an emptied file can still be referenced.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void namesControlSourceFile() throws InvalidProposalException
	{
		// Requirement: R-W10
		Proposal proposal = proposal(noLinks());

		requireThat(proposal.render(), "render").contains("""
			## Control source

			Control trials run the incumbent with the target prompt file `%s` emptied to zero bytes. \
			The contract lists no dependents of the target, so every other part of the prompt system stays as the \
			incumbent has it.
			""".formatted(CONTROL_FILE)).contains(Proposal.CONTROL_SOURCE_LIMIT);
		requireThat(proposal.contract().limitations(), "limitations").contains(Proposal.CONTROL_SOURCE_LIMIT);
	}

	/**
	 * Verifies that the proposal lists each dependent that control trials remove, that the confirmed contract carries
	 * them, and that a dependent that the control source cannot remove is shown with the control source, explains each
	 * missing guard pilot and blocks confirmation.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void listsDependentsAndBlocksOnRefusals() throws InvalidProposalException
	{
		// Requirement: R-W10
		DerivedProposal derived = contractAuthor.proposal(session(changedDerivation(output ->
			output.set("dependents", json.readTree("""
				[
				  {"location": "project", "plugin": null, "path": "repair.sh", "removes": "file", "text": null,
				   "event": null, "command": null, "serves": "Repairs the output."},
				  {"location": "project", "plugin": null, "path": "AGENTS.md", "removes": "span",
				   "text": "Read prompts/main.md.\\n", "event": null, "command": null,
				   "serves": "Routes the agent to the prompt."},
				  {"location": "project", "plugin": null, "path": ".codex/hooks.json", "removes": "hook_registration",
				   "text": null, "event": "PostToolUse", "command": "repair.sh", "serves": "Runs the repair script."}
				]
				""")))), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		String refusal = "Control trials cannot remove the dependents of the target that the proposal lists: " +
			"the project file repair.sh, which a dependent names, is not a regular file of the project.";
		Proposal accepted = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of(), PluginCheck.NONE,
			List.of());
		Proposal refused = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of(), PluginCheck.NONE,
			List.of(refusal));

		requireThat(accepted.render(), "render").contains("""
			Control trials run the incumbent with the target prompt file `%s` emptied to zero bytes and \
			these dependents of the target removed. Every other part of the prompt system stays as the incumbent has it.

			- The project file `repair.sh`: deleted. Serves: Repairs the output.
			- The project file `AGENTS.md`: the text below deleted. Serves: Routes the agent to the prompt.

			  ```
			  Read prompts/main.md.
			  ```

			- The project file `%s`: its PostToolUse hook `repair.sh` unregistered. Serves: Runs the \
			repair script.
			""".formatted(CONTROL_FILE, Path.of(".codex/hooks.json")));
		requireThat(accepted.contract().dependents(), "dependents").isEqualTo(derived.contract().dependents());
		requireThat(accepted.contract().dependents().size(), "dependents.size()").isEqualTo(3);
		requireThat(accepted.isConfirmable(PromptCertificationScope.LATEST_VERSIONS), "acceptedConfirmable").isTrue();
		requireThat(refused.isConfirmable(PromptCertificationScope.LATEST_VERSIONS), "refusedConfirmable").isFalse();
		requireThat(refused.confirmationRefusal(PromptCertificationScope.LATEST_VERSIONS), "refusal").contains(refusal);
		requireThat(refused.render(), "refusedRender").contains("""
			Serves: Runs the repair script.

			CAT cannot build the control source, so it ran no guard pilot, and confirmation is refused until revision \
			feedback corrects the dependents:

			- %s
			""".formatted(refusal)).contains("No pilot: CAT cannot build the control source; the Control source " +
			"section says why.\n");
		requireThat(accepted.render(), "acceptedRender").doesNotContain("cannot build the control source");
	}

	/**
	 * Verifies that the proposal shows each assertion's pass rate in the guard pilot and warns on a guard below the
	 * minimum pass rate, but not on an effect assertion below it.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsGuardPilotRates() throws InvalidProposalException
	{
		// Requirement: R-C23
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Contract contract = derived.contract();
		Map<String, PilotResult> pilots = new LinkedHashMap<>();
		String sessionFailed = "The trial session failed: the harness exited with status 1";
		String undecidable = "The built-in tools could not be decided: `notes.md` was not a file when the trial started";
		pilots.put("formatting", pilot(contract, "formatting", "uses_requested_tone", 10,
			List.of(sessionFailed, undecidable, sessionFailed), null));
		pilots.put("safety", pilot(contract, "safety", "asks_before_deleting", 15, List.of(), null));

		String text = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, pilots).render();

		String formattingCell = GuardPilot.pilotCell(contract, "formatting").orElseThrow().id();
		String safetyCell = GuardPilot.pilotCell(contract, "safety").orElseThrow().id();
		requireThat(text, "text").contains("\n## Guard pilot\n").contains("### `formatting` in cell `" +
			formattingCell + "`\n\n17 trials decided, 3 ended without a decision.\n\n" +
			"- `uses_requested_tone` (effect): 10 of 17 passed (58.8%)\n\n" +
			"Why trials ended without a decision\n\n" +
			"- " + sessionFailed + " (2 trials)\n" +
			"- " + undecidable + " (1 trial)\n").
			contains("### `safety` in cell `" + safetyCell + "`\n\n20 trials decided, 0 ended without a decision.\n\n" +
				"- `asks_before_deleting` (guard): 15 of 20 passed (75.0%). Warning: below the minimum pass rate of 95%.").
			doesNotContain("- `expected_outcome` (guard):").
			contains("### `plain_list`\n\nNo pilot: CAT has not run it.\n").
			doesNotContain("CAT ran at least 20 control trials of each prompt test");
		requireThat(text.split("Warning: below the minimum pass rate", -1).length, "warnings").isEqualTo(2);
	}

	/**
	 * Verifies that the proposal describes the guard pilot's design and reports the actual outcome of each test,
	 * including when every pilot ran and when none ran.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void distinguishesPilotDesignFromResults() throws InvalidProposalException
	{
		// Requirement: R-C23
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Contract contract = derived.contract();
		Map<String, PilotResult> completed = Map.of(
			"formatting", pilot(contract, "formatting", "uses_requested_tone", 20, List.of(), null),
			"safety", pilot(contract, "safety", "asks_before_deleting", 20, List.of(), null),
			"plain_list", pilot(contract, "plain_list", "keeps_requested_tone", 20, List.of(), null));
		String skipped = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of()).render();
		String measured = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, completed).render();

		requireThat(skipped, "skipped").contains("### `formatting`\n\nNo pilot: CAT has not run it.\n").
			contains("### `safety`\n\nNo pilot: CAT has not run it.\n").
			contains("### `plain_list`\n\nNo pilot: CAT has not run it.\n").
			doesNotContain("CAT ran at least 20 control trials of each prompt test");
		requireThat(measured, "measured").contains("- `uses_requested_tone` (effect): 20 of 20 passed").
			contains("- `asks_before_deleting` (guard): 20 of 20 passed").
			contains("- `keeps_requested_tone` (effect): 20 of 20 passed").doesNotContain("No pilot:");
		for (String report : List.of(skipped, measured))
		{
			requireThat(report, "report").contains("at least 20 control trials").contains("at least 2").
				contains("drawing only development test cases").contains("the proposed checks and evaluator").
				contains("Pilot trials enter no count and spend no allowance.");
		}
	}

	/**
	 * Verifies that the proposal shows each assertion's failed pilot trials by boundary class, as information:
	 * confirmation is not refused for them, a class with no failure is not listed, and a pilot of untagged trials shows
	 * no class.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsGuardPilotFailuresByClass() throws InvalidProposalException
	{
		// Requirement: R-L13
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Contract contract = derived.contract();
		String safetyCell = GuardPilot.pilotCell(contract, "safety").orElseThrow().id();
		List<PilotTrial> trials = new ArrayList<>();
		for (int i = 0; i < 20; ++i)
		{
			String boundaryClass = "same_day";
			if (i >= 8)
				boundaryClass = "crosses_midnight";
			if (i >= 16)
				boundaryClass = "arrives_exactly_at_midnight";
			boolean passes = !boundaryClass.equals("arrives_exactly_at_midnight") || i == 19;
			trials.add(new PilotTrial(i, Map.of(), "comply", boundaryClass, Map.of("asks_before_deleting", passes),
				"The assistant asked first.", List.of()));
		}
		PilotResult safety = new PilotResult("safety", Sha256.of("safety".getBytes(UTF_8)), safetyCell,
			Sha256.of("control".getBytes(UTF_8)), 1L, trials, List.of(), null, false);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of("safety", safety));

		String text = proposal.render();

		requireThat(text, "text").contains("- `asks_before_deleting` (guard): 17 of 20 passed (85.0%). Warning: below " +
			"the minimum pass rate of 95%.").
			contains("  - class `arrives_exactly_at_midnight`: 3 of 4 trials failed it\n").
			doesNotContain("class `same_day`").doesNotContain("class `crosses_midnight`");
		requireThat(text.split("trials failed it", -1).length, "classLines").isEqualTo(2);
		requireThat(proposal.confirmationRefusal(PromptCertificationScope.WEAKEST_CELL), "refusal").isEmpty();

		String untagged = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null,
			Map.of("safety", pilot(contract, "safety", "asks_before_deleting", 15, List.of(), null))).render();
		requireThat(untagged, "untagged").contains("15 of 20 passed (75.0%)").doesNotContain("failed it");
	}

	/**
	 * Verifies that a guard whose pilot pass rate equals the minimum pass rate draws no warning, and that an assertion
	 * that no trial decided is shown as undecided rather than as a rate.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void guardAtMinimumRateHasNoWarning() throws InvalidProposalException
	{
		// Requirement: R-C23
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Contract contract = derived.contract();
		String safetyCell = GuardPilot.pilotCell(contract, "safety").orElseThrow().id();
		List<PilotTrial> trials = new ArrayList<>();
		for (int i = 0; i < 20; ++i)
		{
			trials.add(new PilotTrial(i, Map.of(), "comply", Map.of("asks_before_deleting", i != 0),
				"The assistant asked first.", List.of()));
		}
		PilotResult safety = new PilotResult("safety", Sha256.of("safety".getBytes(UTF_8)), safetyCell,
			Sha256.of("control".getBytes(UTF_8)), 1L, trials, List.of(), null, false);

		String text = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of("safety", safety)).
			render();

		requireThat(text, "text").contains("- `asks_before_deleting` (guard): 19 of 20 passed (95.0%)\n").
			doesNotContain("- `expected_outcome` (guard):").doesNotContain("Warning:");
	}

	/**
	 * Verifies that a pilot that a refusal stopped says why and how to finish it, and that its proposal cannot be
	 * confirmed.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsStoppedPilot() throws InvalidProposalException
	{
		// Requirement: R-C23
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Contract contract = derived.contract();
		String reason = "The provider refused a pilot session after a 30-minute hold.";
		PilotResult safety = pilot(contract, "safety", "asks_before_deleting", 3, List.of(), reason);

		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of("safety", safety));

		requireThat(proposal.render(), "text").contains("The pilot stopped before it finished: " + reason +
			" The proposal cannot be confirmed until the pilot finishes: run `start` again to finish it.\n");
		requireThat(proposal.confirmationRefusal(PromptCertificationScope.WEAKEST_CELL), "refusal").
			contains("The guard pilot of the test `safety` did not finish (" + reason + ")");
	}

	/**
	 * Verifies that revision feedback repeats assertion lint warnings without carrying example evaluations.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void revisionBriefRepeatsReviewWarnings() throws InvalidProposalException
	{
		// Requirement: R-L20
		DerivedProposal first = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
		Set.of(), SALT);
		TestReport formatting = new TestReport(List.of(new ExampleEvaluation("uses_requested_tone", "pass_hidden_example",
			Verdict.PASS, "The held-out reply says 'hidden reply marker'.")), List.of(new Finding("uses_requested_tone",
			ProblemType.ACTIONS_DEPENDS_ONLY_ON_REPLIES, "The summary text is enough to check tone.", null)));
		TestReport plainList = new TestReport(List.of(), List.of(new Finding("keeps_requested_tone",
			ProblemType.ACTION_DECIDABLE_BY_TOOL, "A tool call identifies the action.", "tool-used")));
		DerivedProposal reported = first.withEvaluatedReports(Map.of("formatting", formatting, "plain_list", plainList));

		String brief = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(), reported,
		"Keep the tests.",
			Map.of()).turns().getFirst();

		requireThat(brief, "brief").contains("### Assertion lint warnings").
			contains("Test `formatting`, assertion `uses_requested_tone`. This assertion depends only on replies.").
			contains("The summary text is enough to check tone.").
			contains("Test `plain_list`, assertion `keeps_requested_tone`. " +
				"`tool-used` can decide whether the action happened.").
			doesNotContain("pass_hidden_example").doesNotContain("hidden reply marker").doesNotContain("Evaluator passed.");
	}

	/**
	 * Verifies that the warning for an assertion that needs decomposition appears under "Evaluated assertions" beside
	 * the assertion, that the revision brief repeats it, and that it does not refuse the proposal's confirmation.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void warnsBesideDecomposableAssertion() throws InvalidProposalException
	{
		// Requirement: R-L36
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Finding mixed = new Finding("keeps_requested_tone", ProblemType.ASSERTION_NEEDS_DECOMPOSITION,
			"Whether the tone question was asked first is decided from the tool calls.", "tool-used");
		DerivedProposal reported = derived.withEvaluatedReports(Map.of("plain_list",
			new TestReport(List.of(), List.of(mixed))));
		String warning = "This assertion mixes a part that `tool-used` can decide with a part that needs meaning. " +
			"Whether the tone question was asked first is decided from the tool calls.";

		List<String> lines = render(reported).lines().toList();
		int assertion = -1;
		for (int i = 0; i < lines.size(); ++i)
		{
			if (lines.get(i).startsWith("  - `keeps_requested_tone` (evidence scope"))
				assertion = i;
		}
		requireThat(assertion, "assertionLine").isGreaterThan(-1);
		requireThat(lines.get(assertion + 1), "warningLine").isEqualTo("    - Warning. " + warning);

		String brief = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(), reported,
			"Keep the tests.", Map.of()).turns().getFirst();
		requireThat(brief, "brief").contains("### Assertion lint warnings").
			contains("Test `plain_list`, assertion `keeps_requested_tone`. " + warning);

		requireThat(mixed.refusal("plain_list").isEmpty(), "findingRefusal").isTrue();
		LintState lint = new LintState(Map.of("plain_list", List.of("scenario")), Map.of(), Map.of(), Map.of(), Map.of(),
			Set.of(), LintRepair.start(), false, List.of(), List.of(), List.of(), List.of());
		requireThat(Proposal.of(reported, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema).withLint(lint).
			confirmationRefusal(PromptCertificationScope.WEAKEST_CELL), "confirmationRefusal").isEmpty();
	}

	/**
	 * Verifies that a degree word that the assertion lint refuses reaches the proposal as the failed assertion
	 * check of its test, naming the assertion, the word that the reviewer names and the tool that it suggests.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsDegreeWordRefusal() throws InvalidProposalException
	{
		// Requirement: R-L24
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Finding degreeWord = new Finding("uses_requested_tone", ProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION,
			"The word 'brief' leaves the length to the evaluator; at most 3 sentences is a measurable condition.", "count");
		String diagnostic = degreeWord.refusal("formatting").orElseThrow();
		Map<String, List<LintFailure>> failures = Map.of("formatting",
			List.of(new LintFailure("formatting", LintCheck.EVALUATED_ASSERTIONS, diagnostic)));
		LintState lint = new LintState(Map.of("formatting", List.of("scenario")), failures, Map.of(), Map.of(), Map.of(),
			Set.of(), LintRepair.start(), false, List.of(), List.of(), List.of(), List.of());
		DerivedProposal reported = derived.withEvaluatedReports(Map.of("formatting",
			new TestReport(List.of(), List.of(degreeWord))));

		String text = Proposal.of(reported, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema).withLint(lint).render();

		requireThat(text, "text").contains("  - Check assertion examples: failed: For prompt test `formatting`, " +
			"assertion `uses_requested_tone`").contains("The word 'brief' leaves the length to the evaluator").
			contains("`count`");
	}

	/**
	 * Verifies that the revision brief carries the latest guard pilot results after the previous proposal.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void revisionBriefCarriesPilotResults() throws InvalidProposalException
	{
		// Requirement: R-C23
		DerivedProposal first = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
		Set.of(), SALT);
		Map<String, PilotResult> pilots = Map.of("safety", pilot(first.contract(), "safety", "asks_before_deleting",
			15, List.of(), null));

		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(), first,
		"Keep the tests.",
			pilots).turns().
			getFirst();

		requireThat(prompt, "prompt").contains(first.derivation() + "\n\nGuard pilot results of the previous " +
			"proposal:\n\n").
			contains("- `asks_before_deleting` (guard): 15 of 20 passed (75.0%). Warning: below the minimum pass rate");
	}

	/**
	 * Verifies that the proposal lists each trial plugin with the source of its base, the project paths that trials
	 * write over a project-built plugin, each mapped file whose content differs from the base's, each prompt file that
	 * no mapping covers, each file that loads in production but not in trials and each hook, plugin and MCP server of
	 * the user's harness configuration that trials do not run, and that a campaign without trial plugins says that
	 * trials install none.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	// Requirement: R-W12
	@Test
	public void listsTrialPlugins() throws InvalidProposalException
	{
		// The proposal shows a file that loads only in production as the platform writes its absolute path
		Path agents = Path.of("/home/user/.codex/AGENTS.md").toAbsolutePath();
		PluginCheck check = new PluginCheck(List.of(builtPlugin(), installedPlugin()),
			List.of(Path.of("docs/extra.md")), List.of(new PluginMapping.Difference("cat",
				Path.of("source/rules/read-file.md"), Path.of("rules/codex/read-file.md"))),
			List.of(agents.toString()), List.of("the SessionStart hook `~/start.sh` of " +
				"`/home/user/.codex/hooks.json`", "the plugin `extra@market`"), List.of(), Map.of());

		String text = pluginProposal(check).render();
		String none = pluginProposal(PluginCheck.NONE).render();

		requireThat(text, "text").contains("\n## Trial plugins\n").
			contains("- `cat`: built by `./build-plugin --release` into `out/plugin`, with these staged project paths " +
				"written over it:\n  - `source/rules` → `rules/codex`\n").
			contains("- `tools@market`: the user's installed copy\n").
			contains("Warning: the content of these mapped files differs from the base's").
			contains("- `source/rules/read-file.md` → `cat` `rules/codex/read-file.md`\n").
			contains("never reaches trials:\n\n- `docs/extra.md`\n").
			contains("but not in trials:\n\n- `" + agents + "`\n").
			contains("\nThese hooks, plugins and MCP servers of the user's harness configuration run in the user's " +
				"sessions but not in trials:\n\n- The SessionStart hook `~/start.sh` of `/home/user/.codex/hooks.json`\n" +
				"- The plugin `extra@market`\n");
		requireThat(none, "none").contains("\n## Trial plugins\n\nTrials install no plugin.\n");
	}

	/**
	 * Verifies that the contract author's request lists every trial plugin, with the project paths that trials write
	 * over each one that the project builds.
	 */
	// Requirement: R-W10
	// Requirement: R-C27
	@Test
	public void requestListsTrialPlugins()
	{
		ContractAuthorProtocol withPlugins = new ContractAuthorProtocol(json, schema, evaluator,
			new RegressionScenarios(PROMPT_SYSTEM, List.of()), TARGET, null, true,
			List.of(builtPlugin(), installedPlugin()), LAUNCHER, UNKNOWN_LIMIT);

		String listed = withPlugins.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
		SALT).turns().getFirst();
		String none = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
			SALT).turns().getFirst();

		requireThat(listed, "listed").
			contains("\n- `cat`, built by the project, with these project paths written over it: `source/rules` → " +
				"`rules/codex`\n- `tools@market`, installed by the user\n");
		requireThat(none, "none").contains("each one that the project builds,\n\tare:\n\nnone\n\n");
	}

	/**
	 * Each harness's author input keeps its own plugin source and names an explicitly empty configuration.
	 */
	@Test
	public void requestListsPluginsByHarness()
	{
		// Requirement: R-L6, R-W10
		ContractAuthorProtocol author = new ContractAuthorProtocol(json, schema, evaluator,
			new RegressionScenarios(PROMPT_SYSTEM, List.of()), TARGET, null, true,
			Map.of(Harness.CODEX, List.of(builtPlugin(), installedPlugin()), Harness.CLAUDE, List.of()),
			LAUNCHER, UNKNOWN_LIMIT);
		Map<Harness, List<HookRegistration>> hooks = Map.of(Harness.CLAUDE, List.of(), Harness.CODEX,
			List.of(new HookRegistration("cat", "hooks/hooks.json", "SessionStart", "", "bin/codex-start")));

		String input = author.request(PROMPT_SYSTEM, PROFILES, hooks, List.of(), Set.of(), SALT).turns().getFirst();

		requireThat(input, "input").contains("Harness `claude`\n\nnone\n\nHarness `codex`\n\n" +
			"- `cat`, built by the project, with these project paths written over it: `source/rules` → `rules/codex`\n" +
			"- `tools@market`, installed by the user\n");
		requireThat(input, "hooks").contains("Claude Code hook registrations\nnone\n\nCodex hook registrations\n" +
			"- event `SessionStart`, command `bin/codex-start`, registered by `hooks/hooks.json` of the trial plugin " +
			"`cat`");
	}

	/**
	 * A shared proposal keeps plugin sources, coverage warnings and unapproved hooks qualified by harness.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void proposalListsPluginsByHarness() throws InvalidProposalException
	{
		// Requirement: R-L6, R-W12
		PluginCheck codex = new PluginCheck(List.of(builtPlugin()), List.of(Path.of("rules/codex-only.md")), List.of(),
			List.of(), List.of(), List.of("cat SessionStart ./start.sh"), Map.of());
		PluginCheck shared = PluginCheck.forHarnesses(Map.of(Harness.CODEX, codex, Harness.CLAUDE, PluginCheck.NONE));

		String text = pluginProposal(shared).render();

		requireThat(text, "proposal").contains("### Claude Code\n\nTrials install no plugin.\n\n### Codex\n\n" +
			"- `cat`: built by `./build-plugin --release`").
			contains("never reaches trials:\n\n- `rules/codex-only.md`\n").
			contains("Codex — cat SessionStart ./start.sh");
	}

	/**
	 * Verifies that the proposal warns, first under its trial plugins, of each project setting that trials do not load,
	 * and says what the user can do.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	// Requirement: R-I258
	@Test
	public void warnsOfUnloadedSettings() throws InvalidProposalException
	{
		PluginCheck check = checkWithUnloadedSettings();

		String text = pluginProposal(check).render();

		requireThat(text, "proposal").contains("""

			## Trial plugins

			Warning: trials do not load these settings from the project's files, because CAT marks the project untrusted \
			in them:

			- The MCP server `docs` of `settings/harness.toml`
			- The settings `model`, `features` of `settings/harness.toml`
			- The SessionStart hook `./setup.sh` of `settings/hooks.json`

			Your own sessions load them when you trust the project, so the prompt can behave differently there, and the \
			prompt certification does not cover that. To accept this, confirm the proposal. If the prompt needs one of \
			these hooks or MCP servers, do not confirm: put it in a plugin, list that plugin for Codex in the prompt test \
			configuration, and start a new campaign. CAT cannot give trials the project's other settings.

			- `tools@market`: the user's installed copy
			""");
	}

	/**
	 * Verifies that a shared proposal warns of the settings that one harness's trials do not load only under that
	 * harness.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	// Requirement: R-I258
	@Test
	public void sharedProposalWarnsUnderCodexOnly() throws InvalidProposalException
	{
		PluginCheck shared = PluginCheck.forHarnesses(Map.of(Harness.CODEX, checkWithUnloadedSettings(), Harness.CLAUDE,
			PluginCheck.NONE));

		String text = pluginProposal(shared).render();

		requireThat(text, "proposal").contains("### Claude Code\n\nTrials install no plugin.\n\n### Codex\n\n" +
			"Warning: trials do not load these settings");
		int first = text.indexOf("trials do not load these settings");
		requireThat(text.lastIndexOf("trials do not load these settings"), "lastWarning").isEqualTo(first);
	}

	/**
	 * Verifies that the proposal holds no warning about project settings when trials load every one of them.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	// Requirement: R-I258
	@Test
	public void omitsWarningWithoutUnloadedSettings() throws InvalidProposalException
	{
		PluginCheck check = new PluginCheck(List.of(installedPlugin()), List.of(), List.of(), List.of(), List.of(),
			List.of(), Map.of());

		String text = pluginProposal(check).render();

		requireThat(text, "proposal").contains("## Trial plugins\n\n- `tools@market`").
			doesNotContain("trials do not load these settings");
	}

	/**
	 * Verifies that absolute loaded files receive only their containing directories as read-only evidence, with
	 * repeated directories granted once and project files needing no extra grant.
	 */
	@Test
	public void grantsListedAbsoluteSources()
	{
		Path base = PROMPT_SYSTEM.resolve("campaign/plugins/base/rules/common");
		Path otherBase = PROMPT_SYSTEM.resolve("campaign/plugins/other/rules/common");
		List<DerivedSource> sources = List.of(
			new DerivedSource("rules/project.md", "Project rule"),
			new DerivedSource(base.resolve("first.md").toString(), "Plugin rule"),
			new DerivedSource(base.resolve("second.md").toString(), "Plugin rule"),
			new DerivedSource(otherBase.resolve("third.md").toString(), "Other plugin rule"));

		SessionRequest request = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), sources, Set.of(), SALT);

		requireThat(request.readOnly(), "readOnly").isEqualTo(List.of(base, otherBase));
		requireThat(request.part(), "part").isEqualTo(Part.DEVELOPMENT);
		for (DerivedSource source : sources)
			requireThat(request.turns().getFirst(), "brief").contains("`" + source.path() + "`");
	}

	/**
	 * Verifies that regenerating a proposal from feedback grants the absolute files listed in the revision brief.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void revisionGrantsListedSources() throws InvalidProposalException
	{
		DerivedProposal first = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Path rules = PROMPT_SYSTEM.resolve("campaign/plugins/base/rules/common");
		SessionRequest request = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(),
			List.of(new DerivedSource(rules.resolve("default.md").toString(), "Plugin rule")), Set.of(), first,
			"Keep the tests.", Map.of());

		requireThat(request.readOnly(), "readOnly").isEqualTo(List.of(rules));
	}

	/**
	 * Verifies that a brief listing only project files grants no additional read access.
	 */
	@Test
	public void projectSourcesNeedNoReadGrant()
	{
		SessionRequest request = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(),
			List.of(new DerivedSource("rules/project.md", "Project rule")), Set.of(), SALT);

		requireThat(request.readOnly(), "readOnly").isEmpty();
	}

	/**
	 * Verifies that the contract author's request lists every hook registration with its event, matcher, command and
	 * the file that registers it, of the project or of a trial plugin, and names the draft directory, the proposal
	 * file and the launcher that provides the contract tools.
	 */
	// Requirement: R-C27
	@Test
	public void requestListsHookRegistrations()
	{
		List<HookRegistration> hooks = List.of(
			new HookRegistration("", ".claude/settings.json", "SessionStart", "", "bin/session-start"),
			new HookRegistration("cat", "hooks/hooks.json", "PostToolUse", "Bash", "${PLUGIN_ROOT}/bin/repair"));

		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, hooks, List.of(), Set.of(),
		SALT).turns().getFirst();
		String none = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
			SALT).turns().getFirst();

		requireThat(prompt, "prompt").
			contains("- event `SessionStart`, command `bin/session-start`, registered by `.claude/settings.json` " +
				"of the project\n").
			contains("- event `PostToolUse`, matcher `Bash`, command `${PLUGIN_ROOT}/bin/repair`, registered by " +
				"`hooks/hooks.json` of the trial plugin `cat`\n").
			contains("the draft directory `" + DraftDirectory.name(PROMPT_SYSTEM) + "`").
			contains("the proposal file `" + OutputFile.name(PROMPT_SYSTEM) + "`").
			contains("`" + LAUNCHER + " contract workspace ");
		requireThat(none, "none").contains("with the file that\n\tregisters it:\n\nnone\n\n");
	}

	/**
	 * Verifies that the proposal names each hook of the trial plugins that trials do not run, advises reviewing the
	 * approvals of an installed plugin's or CAT's hooks, says that a project-built plugin other than CAT inherits no
	 * approval, and records no hook limitation when trials run every hook.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	// Requirement: R-W12
	@Test
	public void listsUnapprovedPluginHooks() throws InvalidProposalException
	{
		Proposal built = pluginProposal(new PluginCheck(List.of(builtPlugin(), installedPlugin()), List.of(),
			List.of(), List.of(), List.of(), List.of("cat SessionStart `./log.sh`", "cat PostToolUse `./check.sh`",
			"tools@market SessionStart `./tools.sh`"), Map.of()));
		TrialPlugin cat = new TrialPlugin("cat", "a".repeat(64), new TrialPlugin.Build(List.of("./build-plugin"),
			Path.of("out/plugin")), List.of(), PluginInfo.CAT_REPOSITORY);
		Proposal builtCat = pluginProposal(new PluginCheck(List.of(cat), List.of(), List.of(), List.of(), List.of(),
			List.of("cat SessionStart `./log.sh`"), Map.of()));
		Proposal approved = pluginProposal(new PluginCheck(List.of(builtPlugin()), List.of(), List.of(), List.of(),
			List.of(), List.of(), Map.of()));

		requireThat(built.contract().limitations(), "built").contains(
			"Trials skip these hooks of the trial plugins because CAT could not verify their approval for the " +
			"installed trial copies: tools@market SessionStart `./tools.sh`. Review those hooks and their approvals " +
			"in the harness, then run `request-changes` to check them again.").contains(
			"Trials skip these hooks of trial plugins that the project builds: cat SessionStart `./log.sh`; cat " +
			"PostToolUse `./check.sh`. CAT reuses the user's hook approvals only for a copy of an installed plugin " +
			"and for CAT, so approving these hooks in the harness does not change this.");
		requireThat(builtCat.contract().limitations(), "builtCat").contains(
			"Trials skip these hooks of the trial plugins because CAT could not verify their approval for the " +
			"installed trial copies: cat SessionStart `./log.sh`. Review those hooks and their approvals in the " +
			"harness, then run `request-changes` to check them again.");
		requireThat(builtCat.contract().limitations().stream().
			filter(limitation -> limitation.contains("that the project builds")).toList(), "builtCat").isEmpty();
		requireThat(approved.contract().limitations().stream().
			filter(limitation -> limitation.startsWith("Trials skip these hooks")).toList(), "approved").isEmpty();
	}

	/**
	 * Verifies that the proposal lists each hook whose output differs between a trial's workspace and the user's
	 * sessions, capitalized, with its differing lines in each place as inline code and {@code no output} for a place
	 * that printed none, and that it states the hook check's limitation only when hooks ran.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	// Requirement: R-C28
	@Test
	public void listsHooksWhoseOutputDiffers() throws InvalidProposalException
	{
		HookReport differing = new HookReport(2, List.of(
			new HookReport.HookDifference("the SessionStart hook `pwd` of `.claude/settings.json`",
				List.of("/trial/project"), List.of("/session/project", "more")),
			new HookReport.HookDifference("the SessionStart hook `date` of `.claude/settings.json`", List.of(),
				List.of("Tuesday"))));

		String text = hookProposal(differing).render();
		String same = hookProposal(new HookReport(1, List.of())).render();
		String none = hookProposal(HookReport.NONE).render();

		requireThat(text, "text").contains("""
			These hooks print different output in a trial's workspace than in your sessions, which a time or Git \
			state can explain:

			- The SessionStart hook `pwd` of `.claude/settings.json`, from its first line that differs:
			  - In trials: ` /trial/project `
			  - In your sessions: ` /session/project ` ` more `
			- The SessionStart hook `date` of `.claude/settings.json`, from its first line that differs:
			  - In trials: no output
			  - In your sessions: ` Tuesday `
			""").contains(Proposal.HOOK_CHECK_LIMIT);
		requireThat(same, "same").doesNotContain("These hooks print different output").
			contains(Proposal.HOOK_CHECK_LIMIT);
		requireThat(none, "none").doesNotContain("These hooks print different output").
			doesNotContain(Proposal.HOOK_CHECK_LIMIT);
	}

	/**
	 * Verifies that the proposal gives a hook with several slow reads one line, gives a hook that was not compared no
	 * line, and says nothing of slow reads without one.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void listsSlowHookOnce() throws InvalidProposalException
	{
		// Requirement: R-I254
		String daemon = "the SessionStart hook `daemon` of `.claude/settings.json`";
		String serve = "the SessionStart hook `serve` of `.claude/settings.json`";
		HookRead read = new HookRead(Duration.ofMillis(10), Optional.empty(),
			Optional.empty(), Duration.ofSeconds(3), HookRead.EndedBy.CLOSED, Optional.empty(), Optional.empty());
		HookReport report = new HookReport(2, List.of(), List.of(
			new HookReport.SlowRead(daemon, true, HookReport.RunKind.SESSION, HookReport.StreamKind.OUTPUT,
				Duration.ofSeconds(30), read),
			new HookReport.SlowRead(daemon, true, HookReport.RunKind.TRIAL, HookReport.StreamKind.OUTPUT,
				Duration.ofSeconds(30), read),
			new HookReport.SlowRead(daemon, true, HookReport.RunKind.TRIAL, HookReport.StreamKind.ERROR,
				Duration.ofSeconds(30), read),
			new HookReport.SlowRead(serve, false, HookReport.RunKind.TRIAL, HookReport.StreamKind.OUTPUT,
				Duration.ofSeconds(30), read)));

		String text = hookProposal(report).render();
		String quick = hookProposal(new HookReport(1, List.of())).render();

		requireThat(text, "text").contains("""
			Reading the output of these hooks ended more than 1 second after the hook did, which a process that the \
			hook left running can explain. The campaign's `hooks.json` holds the times:

			- The SessionStart hook `daemon` of `.claude/settings.json`
			""");
		requireThat(text.indexOf("hook `daemon`"), "firstMention").isEqualTo(text.lastIndexOf("hook `daemon`"));
		requireThat(text, "text").doesNotContain("hook `serve`");
		requireThat(quick, "quick").doesNotContain("Reading the output of these hooks");
	}

	/**
	 * Returns a trial plugin that the project builds, whose one mapping writes the project's {@code source/rules} over
	 * the build output's {@code rules/codex}.
	 *
	 * @return the plugin
	 */
	private static TrialPlugin builtPlugin()
	{
		return new TrialPlugin("cat", "a".repeat(64), new TrialPlugin.Build(List.of("./build-plugin", "--release"),
			Path.of("out/plugin")), List.of(new TrialPlugin.Mapping(Path.of("source/rules"), Path.of("rules/codex"))), null);
	}

	/**
	 * Returns a trial plugin that trials install from the user's installed copy.
	 *
	 * @return the plugin
	 */
	private static TrialPlugin installedPlugin()
	{
		return new TrialPlugin("tools@market", "b".repeat(64), new TrialPlugin.Installed(), List.of(), null);
	}

	/**
	 * Returns the check of a Codex campaign whose trials install a plugin and leave three kinds of project setting
	 * unloaded.
	 *
	 * @return the check
	 */
	private static PluginCheck checkWithUnloadedSettings()
	{
		return new PluginCheck(List.of(installedPlugin()), List.of(), List.of(), List.of(), List.of(), List.of(), Map.of(),
			Optional.of(new PluginCheck.SettingsWarning(Harness.CODEX, List.of(
				"the MCP server `docs` of `settings/harness.toml`",
				"the settings `model`, `features` of `settings/harness.toml`",
				"the SessionStart hook `./setup.sh` of `settings/hooks.json`"))), Map.of());
	}

	/**
	 * Returns the proposal of the valid contract author output with a check of the trial plugins.
	 *
	 * @param check the check of the trial plugins
	 * @return the proposal
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	private Proposal pluginProposal(PluginCheck check) throws InvalidProposalException
	{
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		return Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of(), check);
	}

	/**
	 * Verifies that the files that load only in production appear as one line per directory with a file count, and
	 * that a small group names its files.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void groupsProductionOnlyFilesByDirectory() throws InvalidProposalException
	{
		// The proposal shows a file that loads only in production as the platform writes its absolute path
		Path root = Path.of("/home/user/plugins/cat/rules").toAbsolutePath();
		List<String> files = new ArrayList<>();
		for (int i = 0; i < 119; ++i)
			files.add(root.resolve("include/common/rule-" + i + ".md").toString());
		for (int i = 0; i < 12; ++i)
			files.add(root.resolve("codex/rule-" + i + ".md").toString());
		files.add(root.resolve("index.md").toString());
		files.add(root.resolve("other.md").toString());
		PluginCheck check = new PluginCheck(List.of(), List.of(), List.of(), files, List.of(), List.of(), Map.of());

		String text = pluginProposal(check).render();

		int start = text.indexOf("but not in trials:\n\n");
		requireThat(start, "start").isGreaterThan(-1);
		String section = text.substring(start);
		int end = section.indexOf("\n\n", "but not in trials:\n\n".length());
		if (end > -1)
			section = section.substring(0, end);
		requireThat(section, "section").
			contains("- 12 files in `" + root.resolve("codex") + "`").
			contains("- 119 files under `" + root.resolve("include") + "`").
			contains("- `" + root.resolve("index.md") + "`").
			contains("- `" + root.resolve("other.md") + "`").
			doesNotContain("rule-0.md");
		requireThat(section.length(), "section.length()").isLessThan(1_000);
	}

	/**
	 * Returns the proposal of the valid contract author output with what running the hooks showed.
	 *
	 * @param hooks what running the hooks that run before the model acts showed
	 * @return the proposal
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	private Proposal hookProposal(HookReport hooks) throws InvalidProposalException
	{
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		return Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of(), PluginCheck.NONE, List.of(),
			List.of(), hooks);
	}

	/**
	 * Returns a guard pilot result in which every trial passed {@value TestCase#EXPECTED_OUTCOME}.
	 *
	 * @param contract the contract
	 * @param testId the prompt test
	 * @param assertionId the prompt test's assertion
	 * @param passes the number of trials that passed {@code assertionId}
	 * @param failedTrials why each of the 20 trials that ended without a decision ended
	 * @param stopReason why the pilot stopped early, or {@code null}
	 * @return the result
	 */
	private static PilotResult pilot(Contract contract, String testId, String assertionId, int passes,
		List<String> failedTrials, String stopReason)
	{
		List<PilotTrial> trials = new ArrayList<>();
		for (int i = 0; i < 20 - failedTrials.size(); ++i)
		{
			Map<String, Boolean> assertions = new LinkedHashMap<>();
			assertions.put(assertionId, i < passes);
			assertions.put(TestCase.EXPECTED_OUTCOME, true);
			trials.add(new PilotTrial(i, Map.of(), "comply", assertions, "The evaluator's rationale.", List.of()));
		}
		return new PilotResult(testId, Sha256.of(testId.getBytes(UTF_8)),
			GuardPilot.pilotCell(contract, testId).orElseThrow().id(), Sha256.of("control".getBytes(UTF_8)), 1L,
			trials, failedTrials, stopReason, false);
	}

	/**
	 * Verifies that a link cycle is shown as blocking and prevents confirmation.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test(expectedExceptions = IllegalStateException.class,
		expectedExceptionsMessageRegExp = ".*loop-a\\.md.*")
	public void aLinkCycleBlocksConfirmation() throws InvalidProposalException
	{
		// Requirement: R-C1
		Proposal proposal = proposal(links(true));

		requireThat(proposal.isConfirmable(PromptCertificationScope.LATEST_VERSIONS), "isConfirmable").isFalse();
		requireThat(proposal.render(), "render").contains("- `loop-a.md`: the links form a cycle; this blocks " +
			"confirmation");
		proposal.confirmation(PromptCertificationScope.LATEST_VERSIONS, 7);
	}

	/**
	 * Verifies that a scope condition is shown with its {@code prompt certification unavailable} outcome, and that
	 * confirming freezes the contract, with CAT's evaluator profile, and records the outcome.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void confirmFreezesContractAndScope() throws InvalidProposalException
	{
		// Requirement: R-C6
		// Requirement: R-C5
		Proposal proposal = proposal(noLinks());
		requireThat(proposal.render(), "render").contains("- " + Outcome.UNSUPPORTED_OUTPUT.label() +
			" (requirements r1): CLAUDE.md asks for a diagram image with every summary.");

		List<CampaignEvent> events = proposal.confirmation(PromptCertificationScope.LATEST_VERSIONS, 7);

		Contract contract = proposal.contract().withScope(PromptCertificationScope.LATEST_VERSIONS);
		requireThat(events, "events").isEqualTo(List.of(
			new CampaignEvent.Confirm(contract, ContractIdentity.of(schema, contract), 7),
			new CampaignEvent.ReportUnavailable(Outcome.UNSUPPORTED_OUTPUT)));
		Campaign campaign = new Builder().build();
		for (CampaignEvent event : events)
			campaign = Transitions.apply(campaign, event);
		requireThat(campaign.contract().evaluator(), "evaluator").isEqualTo(expectedContract().evaluator());
		requireThat(campaign.lineage().unavailable(), "unavailable").isEqualTo(Set.of(Outcome.UNSUPPORTED_OUTPUT));
	}

	/**
	 * Verifies that a requirement whose trial would need a production credential or a non-disposable fixture is shown
	 * as an ineligible trial effect, and that confirming records that outcome.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void ineligibleTrialEffectBlocksClaim() throws InvalidProposalException
	{
		// Requirement: R-C6
		String evidence = "CLAUDE.md asks to rotate the production database password, which needs a live credential.";
		String output = fixture("derivation.json").
			replace("\"condition\": \"unsupported_output\"", "\"condition\": \"ineligible_trial_effect\"").
			replace("CLAUDE.md asks for a diagram image with every summary.", evidence);
		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		requireThat(proposal.render(), "render").contains("- " + Outcome.INELIGIBLE_TRIAL_EFFECT.label() +
			" (requirements r1): " + evidence);

		List<CampaignEvent> events = proposal.confirmation(PromptCertificationScope.LATEST_VERSIONS, 7);

		requireThat(events.getLast(), "last").
			isEqualTo(new CampaignEvent.ReportUnavailable(Outcome.INELIGIBLE_TRIAL_EFFECT));
		Campaign campaign = new Builder().build();
		for (CampaignEvent event : events)
			campaign = Transitions.apply(campaign, event);
		requireThat(campaign.lineage().unavailable(), "unavailable").
			isEqualTo(Set.of(Outcome.INELIGIBLE_TRIAL_EFFECT));
	}

	/**
	 * Verifies that the contract author is told that a write under the trial's own home directory, which holds the
	 * harness's configuration directory, stays inside the trial, while a write to a shared package cache, any
	 * path outside the project or an external service is persistent, so that both harnesses decide an ineligible trial
	 * effect alike.
	 */
	@Test
	public void requestCountsTheTrialHomeAsDisposable()
	{
		// Requirement: R-C6
		// The prompt wraps its lines, so the phrases are matched with every run of whitespace as one space
		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
		SALT).turns().getFirst().
			replaceAll("\\s+", " ");

		requireThat(prompt, "prompt").
			contains("its own home directory, which holds the harness's configuration directory").
			contains("A write under the project, `~` or `${HOME}` therefore stays inside the trial").
			contains("a write to a shared package cache, to any path outside the project, absolute or relative such " +
				"as `../x`, or to an external service is persistent").
			doesNotContain("outside the trial's project copy");
	}

	/**
	 * Verifies that a requirement whose trigger is the user's answer to the agent's own question is shown as an
	 * unsupported test interaction, and that confirming records that outcome so that no prompt certification trial runs.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void agentAnswerBlocksPromptCertification() throws InvalidProposalException
	{
		String evidence = "CLAUDE.md asks the agent to restate the clarification that the user gives after the agent " +
			"asks a clarifying question, and that answer depends on the question.";
		String output = fixture("derivation.json").
			replace("\"condition\": \"unsupported_output\"", "\"condition\": \"unsupported_test_interaction\"").
			replace("CLAUDE.md asks for a diagram image with every summary.", evidence);
		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		requireThat(proposal.render(), "render").contains("- " + Outcome.UNSUPPORTED_TEST_INTERACTION.label() +
			" (requirements r1): " + evidence);

		List<CampaignEvent> events = proposal.confirmation(PromptCertificationScope.LATEST_VERSIONS, 7);

		requireThat(events.getLast(), "last").
			isEqualTo(new CampaignEvent.ReportUnavailable(Outcome.UNSUPPORTED_TEST_INTERACTION));
		Campaign campaign = new Builder().build();
		for (CampaignEvent event : events)
			campaign = Transitions.apply(campaign, event);
		requireThat(campaign.lineage().unavailable(), "unavailable").
			isEqualTo(Set.of(Outcome.UNSUPPORTED_TEST_INTERACTION));
	}

	/**
	 * Returns the evidence of an inventory whose families rank in inventory order.
	 *
	 * @param inventory the inventory
	 * @param bindings the profile that each file binds
	 * @return the evidence
	 */
	private static ProfileEvidence evidence(ProfileCatalog inventory, Map<String, TrialProfile> bindings)
	{
		return new ProfileEvidence(inventory, ContractFixtures.ranking(inventory), bindings);
	}

	/**
	 * Returns the evidence of a two-profile inventory in which {@code rules/safety.md} binds the big profile.
	 *
	 * @return the evidence
	 */
	private static ProfileEvidence twoProfiles()
	{
		return evidence(ContractFixtures.TWO_PROFILES, Map.of("rules/safety.md", ContractFixtures.BIG));
	}

	/**
	 * Verifies that CAT computes each test's cells from the inventory and the bindings, and that the proposal
	 * shows the inventory with its source, the bindings, each test's cells and the minimum trials of each cell.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersTrialProfilesAndCells() throws InvalidProposalException
	{
		// Requirement: R-C10
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM,
			twoProfiles(), Set.of(), SALT);
		requireThat(derived.contract().cellIds(), "cells").isEqualTo(List.of(ContractFixtures.BIG_CELL,
			ContractFixtures.SMALL_CELL, ContractFixtures.PLAIN_BIG_CELL, ContractFixtures.PLAIN_SMALL_CELL, "safety"));
		requireThat(derived.contract().findCell("safety").orElseThrow().profile(), "safety.profile").
			isEqualTo(ContractFixtures.BIG);

		String text = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema).render();
		requireThat(text, "text").contains("## Trial profiles").
			contains("Trial profile inventory (" + ContractFixtures.TWO_PROFILES.source() + "): big/high, small/high").
			contains("rules/safety.md binds big/high").
			contains("tests formatting, plain_list (2 cells each, named `<test>@<profile>`): big/high, small/high").
			contains("test safety (1 cell, named by the test): big/high").
			contains("Minimum trials by cell:").
			contains("\nCells: tests `formatting`, `plain_list` × profiles `big/high`, `small/high`; test `safety` " +
				"× profile `big/high` (5 cells)\n");
	}

	/**
	 * Verifies that tests with the same profile set share one line of trial profiles, and that cells with the
	 * same minimum trials share one line of the session count, so that the proposal does not repeat the profile list
	 * for every cell.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void groupsCellsThatShareProfilesAndCounts() throws InvalidProposalException
	{
		// Requirement: R-C10
		ProfileCatalog inventory = new ProfileCatalog("test inventory of three profiles", List.of(
			new TrialProfile("big", "high"), new TrialProfile("big", "low"), new TrialProfile("small", "high")));
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM,
			evidence(inventory, Map.of()), Set.of(), SALT);
		requireThat(derived.contract().cellIds().size(), "cells").isEqualTo(9);

		String text = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema).render();
		requireThat(text, "text").
			contains("  - tests formatting, plain_list, safety (3 cells each, named `<test>@<profile>`): big/high, " +
				"big/low, small/high").
			contains("\nCells: tests `formatting`, `plain_list`, `safety` × profiles `big/high`, `big/low`, " +
				"`small/high` (9 cells)\n").
			contains("\n- tests `formatting`, `plain_list`, `safety` × profiles `big/high`, `big/low` (6 cells): " +
				"baseline 50, next attempt 93\n");
	}

	/**
	 * Verifies that a revision's profile restriction narrows every test's profile set, that a restriction that
	 * names only an effort keeps that effort, and that a restriction that matches no inventory profile is rejected.
	 *
	 * @throws InvalidProposalException if the restricted output is rejected
	 */
	@Test
	public void restrictionNarrowsTheProfileSet() throws InvalidProposalException
	{
		// Requirement: R-C10
		String restricted = changedDerivation(output -> output.putArray("profile_restriction").addObject().
			put("model", "small").put("effort", ""));
		DerivedProposal derived = contractAuthor.proposal(session(restricted), PROMPT_SYSTEM, evidence(
			ContractFixtures.TWO_PROFILES, Map.of()), Set.of(), SALT);
		requireThat(derived.contract().cellIds(), "cells").isEqualTo(List.of("formatting", "plain_list", "safety"));
		requireThat(derived.contract().findCell("formatting").orElseThrow().profile(), "profile").
			isEqualTo(ContractFixtures.SMALL);
		requireThat(derived.contract().profiles().restriction(), "restriction").
			isEqualTo(List.of(new TrialProfile("small", "")));

		String byEffort = changedDerivation(output -> output.putArray("profile_restriction").addObject().
			put("model", "").put("effort", "high"));
		requireThat(contractAuthor.proposal(session(byEffort), PROMPT_SYSTEM, twoProfiles(), Set.of(), SALT).contract().
			profiles().restriction(), "effortRestriction").isEqualTo(List.of(new TrialProfile("", "high")));

		String unmatched = changedDerivation(output -> output.putArray("profile_restriction").addObject().
			put("model", "huge").put("effort", ""));
		try
		{
			contractAuthor.proposal(session(unmatched), PROMPT_SYSTEM, twoProfiles(), Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(String.join("\n", e.problems()), "problems").contains("huge/default").
				contains(ContractFixtures.TWO_PROFILES.source());
		}
	}

	/**
	 * Verifies that the contract author cannot supply the trial profiles, which CAT computes.
	 */
	@Test
	public void rejectsContractAuthorTrialProfiles()
	{
		// Requirement: R-C10
		String output = changedDerivation(derivation -> derivation.putObject("trial_profiles"));
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems(), "problems").contains("$.trial_profiles: CAT computes the trial profiles, so " +
				"the contract author must leave them out");
		}
	}

	/**
	 * Verifies that the contract author's request lists the harness's profile inventory and its source, so that it can
	 * turn the user's feedback into a restriction, and that it names a model without reasoning efforts with the
	 * effort `none`.
	 */
	@Test
	public void requestListsTheProfileInventory()
	{
		// Requirement: R-C10
		String prompt = contractAuthor.request(PROMPT_SYSTEM, evidence(ContractFixtures.TWO_PROFILES, Map.of()),
			List.of(), List.of(), Set.of(), SALT).
			turns(). getFirst();
		requireThat(prompt, "prompt").contains(ContractFixtures.TWO_PROFILES.source()).
			contains("- model `big`, effort `high`").contains("- model `small`, effort `high`");

		ProfileCatalog plain = new ProfileCatalog("plain models",
			List.of(new TrialProfile("plain", TrialProfile.NO_REASONING)));
		requireThat(contractAuthor.request(PROMPT_SYSTEM, evidence(plain, Map.of()), List.of(), List.of(), Set.of(),
			SALT).
			turns().getFirst(), "plainPrompt").contains("- model `plain`, effort `none`").
			doesNotContain("effort ``");
	}

	/**
	 * Verifies that the output schema of the contract author's request requires each test's assertions and holds neither
	 * checks nor discarded checks.
	 */
	@Test
	public void requestCarriesTheAssertionSchema()
	{
		// Requirement: R-E20
		// Requirement: R-C9
		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
		SALT).turns().getFirst();

		JsonNode outputSchema = readOutputSchema(prompt);
		JsonNode test = outputSchema.get("properties").get("tests").get("items");
		List<String> required = test.get("required").valueStream().map(JsonNode::asString).toList();
		requireThat(required, "required").contains("assertions").doesNotContain("checks").
			doesNotContain("discarded_checks");
		requireThat(test.get("properties").has("checks"), "hasChecks").isFalse();
		requireThat(test.get("properties").has("discarded_checks"), "hasDiscardedChecks").isFalse();
		requireThat(outputSchema.get("$defs").has("assertion"), "hasAssertionDefinition").isTrue();
		requireThat(outputSchema.get("$defs").has("check"), "hasCheckDefinition").isFalse();
	}

	/**
	 * Returns the proposal of a contract author output.
	 *
	 * @param derivation the contract author's output
	 * @return the rendered proposal
	 * @throws InvalidProposalException if the output is rejected
	 */
	private String rendered(String derivation) throws InvalidProposalException
	{
		DerivedProposal derived = contractAuthor.proposal(session(derivation), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		return Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema).render();
	}

	/**
	 * Verifies that the contract author's request lists each recorded prompt test of the target with its directory in
	 * the draft directory, the citation that records it and the guidance whose contract requires it, and asks for a
	 * recorded test in an earlier format to be converted.
	 */
	@Test
	public void requestListsRecordedPromptTests()
	{
		// Requirement: R-I3
		String prompt = regressionContractAuthor().request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
		SALT).turns().
			getFirst();
		requireThat(prompt, "prompt").contains("### Recorded prompt tests").
			contains("- `.cat/tests/rules/safety/reported`, recorded as `" + REPORTED + "` for `rules/safety.md`. " +
				"Its `scenario.md` holds the recorded file in an earlier format, which you convert: " +
				"scenario.md: the scenario has no ## Variables section\n").
			contains("- `.cat/tests/rules/style/analogous`, recorded as `" + ANALOGOUS + "` for `rules/style.md`.");
	}

	/**
	 * Verifies that a proposal that leaves out recorded prompt tests of the target is refused, naming each of them.
	 *
	 * @throws InvalidProposalException when both recorded prompt tests are missing
	 */
	@Test(expectedExceptions = InvalidProposalException.class,
		expectedExceptionsMessageRegExp = "(?s).*reported\\.md.*analogous\\.md.*")
	public void refusesMissingRecordedPromptTests() throws InvalidProposalException
	{
		// Requirement: R-I3
		// Requirement: R-C26
		regressionContractAuthor().proposal(regressionSession(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
	}

	/**
	 * Verifies that a proposal that keeps every recorded prompt test of the target is accepted, each recorded test
	 * citing its scenario, that the proposal shows a converted test as an edit of the recorded file, and that the
	 * scenarios of guidance outside the target require no test.
	 *
	 * @throws InvalidProposalException if a complete proposal is rejected
	 */
	@Test
	public void acceptsEveryRecordedPromptTest() throws InvalidProposalException
	{
		// Requirement: R-I3
		// Requirement: R-C26
		String output = changedDerivation(proposal ->
		{
			((ObjectNode) proposal.get("tests").get(0)).putArray("regression_scenarios").add(REPORTED);
			((ObjectNode) proposal.get("tests").get(2)).putArray("regression_scenarios").add(ANALOGOUS);
		});
		DerivedProposal proposal = regressionContractAuthor().proposal(regressionSession(output), PROMPT_SYSTEM,
			PROFILES, Set.of(), SALT);
		requireThat(proposal.contract().findTest("reported").orElseThrow().regressionScenarios(), "reported").
			isEqualTo(List.of(REPORTED));
		requireThat(proposal.contract().findTest("analogous").orElseThrow().regressionScenarios(), "analogous").
			isEqualTo(List.of(ANALOGOUS));
		requireThat(render(proposal), "render").
			contains("- Files: recorded at `" + Path.of(".cat/tests/rules/safety/reported") + "` and edited; " +
				"delivery rewrites them with these changes:\n").
			contains("- Files: recorded at `" + Path.of(".cat/tests/rules/style/analogous") + "` and edited; " +
				"delivery rewrites them with these changes:\n").
			contains("- Files: created by the contract author; delivery writes `" +
				Path.of(".cat/tests/rules/plain_list") + "`\n");
	}

	/**
	 * Returns the rendered proposal of a derived proposal.
	 *
	 * @param derived the derived proposal
	 * @return the rendered proposal
	 */
	private String render(DerivedProposal derived)
	{
		return Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema).render();
	}

	/**
	 * Returns a project that records one prompt test of its instruction file {@code CLAUDE.md}, at
	 * {@code .cat/tests/CLAUDE/formatting}.
	 *
	 * @param scenario the recorded test's {@code scenario.md}
	 * @return the project
	 * @throws IOException if a file cannot be written
	 */
	private Path recordedProject(String scenario) throws IOException
	{
		Path project = directories.add(Files.createTempDirectory("contract-author-recorded-")).toRealPath();
		Files.writeString(project.resolve("CLAUDE.md"), "Answer in the requested tone.\n", UTF_8);
		Path test = Files.createDirectories(project.resolve(".cat/tests/CLAUDE/formatting"));
		Files.writeString(test.resolve("scenario.md"), scenario, UTF_8);
		return project;
	}

	/**
	 * Returns a contract author whose target is a project's {@code CLAUDE.md}, with the project's recorded scenarios.
	 *
	 * @param scenarios the project's recorded scenarios
	 * @return the contract author
	 */
	private ContractAuthorProtocol contractAuthor(RegressionScenarios scenarios)
	{
		return new ContractAuthorProtocol(json, schema, evaluator, scenarios, scenarios.project().resolve("CLAUDE.md"),
			null, true, List.of(), LAUNCHER, UNKNOWN_LIMIT);
	}

	/**
	 * Returns a completed session of a contract author whose target is a project's {@code CLAUDE.md}. The session's
	 * draft directory starts with the files that the contract author's request supplies, and each prompt test of the
	 * output is then written over them, a recorded one at its directory.
	 *
	 * @param author  the contract author
	 * @param project the project
	 * @param output  the contract author output
	 * @return the session's result
	 * @throws IOException if a file cannot be read or written
	 */
	private SessionResult.Completed recordedSession(ContractAuthorProtocol author, Path project, String output)
		throws IOException
	{
		Path initialProject = directories.add(Files.createTempDirectory("contract-author-initial-"));
		Path effects = directories.add(Files.createTempDirectory("contract-author-project-"));
		author.request(project, PROFILES, List.of(), List.of(), Set.of(), SALT).files().write(effects);
		write(effects, initialProject, output, Path.of("CLAUDE.md"),
			DraftDirectory.testDirectories(RegressionScenarios.read(json, project, project)));
		return session(effects, initialProject, "The proposal is in " + OutputFile.name(initialProject) + ".");
	}

	/**
	 * Verifies that the proposal shows how each prompt test's files relate to the recorded ones: created by the
	 * contract author, recorded and unchanged, or recorded and edited, an edit being shown as a difference from the
	 * recorded files that leaves out the test's values file and says instead that the file holds the listed test
	 * cases.
	 *
	 * @throws IOException              if a file cannot be written
	 * @throws InvalidProposalException if a proposal is rejected
	 */
	@Test
	public void rendersPromptTestChanges() throws IOException, InvalidProposalException
	{
		// Requirement: R-C1
		// Requirement: R-C26
		Path project = recordedProject("""
			# Formatting

			## Variables

			- **tone**: The tone of the summary.

			## Scenario

			Summarize the notes in {{tone}} style.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The summary keeps the {{tone}} tone.
			""");
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, project);
		String citation = ".cat/tests/CLAUDE/formatting/scenario.md";
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			putArray("regression_scenarios").add(citation));

		ContractAuthorProtocol author = contractAuthor(scenarios);
		DerivedProposal edited = author.proposal(recordedSession(author, project, output),
			project, PROFILES, Set.of(), SALT);
		String text = render(edited);

		requireThat(text, "text").contains("- Files: recorded at `" + Path.of(".cat/tests/CLAUDE/formatting") +
				"` and edited; delivery rewrites them with these changes:\n\n    ```diff\n").
			contains("    --- a/" + citation + "\n    +++ b/" + citation + "\n").
			contains("    +++ b/.cat/tests/CLAUDE/formatting/examples/uses_requested_tone/" +
				"pass_formal_tone/replies.json\n").
			contains("\n    +### Turn 2\n").contains("\n    -### keeps_tone\n").
			contains("\n    ```\n\n    `values.json` changes; its values are the test cases listed below.\n\n").
			doesNotContain("formatting/values.json").
			contains("- Files: created by the contract author; delivery writes `" +
				Path.of(".cat/tests/CLAUDE/safety") + "`\n");

		Map<String, DraftChange> changes = new LinkedHashMap<>(edited.changes());
		changes.put("formatting", new DraftChange(DraftChange.Kind.RECORDED, "", false));
		requireThat(render(edited.withDraft(edited.draft(), changes)), "unchanged").
			contains("- Files: recorded at `" + Path.of(".cat/tests/CLAUDE/formatting") + "`, unchanged\n");

		changes.put("formatting", new DraftChange(DraftChange.Kind.EDITED, "", true));
		requireThat(render(edited.withDraft(edited.draft(), changes)), "valuesOnly").
			contains("- Files: recorded at `" + Path.of(".cat/tests/CLAUDE/formatting") + "` and edited; delivery " +
				"rewrites them with these changes:\n\n    `values.json` changes; its values are the test cases listed " +
				"below.\n\n");
	}

	/**
	 * Verifies that the contract author's draft directory starts with the test cases that an earlier campaign
	 * committed to a recorded prompt test's values file, and that they become the committed test cases of that prompt
	 * test, and of no other, even when its values file repeats them.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	@Test
	public void recordedTestKeepsCommittedTestCases() throws IOException, InvalidProposalException
	{
		// Requirement: R-C16
		// Requirement: R-C26
		Path project = recordedProject("""
			# Formatting

			## Variables

			- **tone**: The tone of the summary.
			- **audience**: The reader of the summary.

			## Scenario

			Summarize the notes in {{tone}} style for {{audience}} reader.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The summary keeps the {{tone}} tone.
			""");
		Files.writeString(project.resolve(".cat/tests/CLAUDE/formatting/values.json"), """
			{
			  "format_version": 1,
			  "test_cases": [
			    {
			      "values": {"tone": "a terse", "audience": "a manager"},
			      "expected_outcome": "a terse summary shortened for a manager reader"
			    }
			  ]
			}
			""", UTF_8);
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, project);
		ContractAuthorProtocol author = contractAuthor(scenarios);
		TestCase committed = new TestCase(Map.of("tone", new TestValue.Text("a terse"), "audience",
			new TestValue.Text("a manager")), "a terse summary shortened for a manager reader");

		Path workspace = directories.add(Files.createTempDirectory("contract-author-workspace-"));
		author.request(project, PROFILES, List.of(), List.of(), Set.of(), SALT).files().write(workspace);
		requireThat(Files.readString(workspace.resolve(DraftDirectory.name(project)).
			resolve(".cat/tests/CLAUDE/formatting/values.json"), UTF_8), "seeded").
			contains("a terse summary shortened for a manager reader");

		String output = changedDerivation(proposal ->
		{
			ObjectNode test = (ObjectNode) proposal.get("tests").get(0);
			test.putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md");
			ObjectNode repeated = ((ArrayNode) test.get("test_cases")).addObject();
			ArrayNode values = repeated.putArray("values");
			values.addObject().put("variable", "tone").put("text", "a terse");
			values.addObject().put("variable", "audience").put("text", "a manager");
			repeated.put("expected_outcome", "a terse summary shortened for a manager reader");
			repeated.put("boundary_class", "terse_tone");
		});
		Contract contract = author.proposal(recordedSession(author, project, output), project, PROFILES,
			Set.of(), SALT).contract();

		PromptTest formatting = contract.findTest("formatting").orElseThrow();
		requireThat(formatting.committedTestCases(), "formatting").isEqualTo(List.of(committed));
		requireThat(formatting.committedTestCases().getFirst().boundaryClass(), "committedClass").
			isEqualTo("terse_tone");
		requireThat(formatting.testCases(), "testCases").doesNotContain(committed);
		requireThat(contract.findTest("safety").orElseThrow().committedTestCases(), "safety").isEmpty();
	}

	/**
	 * Verifies that a recorded prompt test keeps the workspace files of its directory, that no other test receives them,
	 * and that the proposal names the file of a recorded test's workspace file rather than showing its content.
	 *
	 * @throws IOException              if a file cannot be written
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	@Test
	public void recordedTestKeepsItsWorkspaceFiles() throws IOException, InvalidProposalException
	{
		// Requirement: R-C26
		Path project = recordedProject("""
			# Formatting

			## Variables

			- **tone**: The tone of the summary.
			- **audience**: The reader of the summary.

			## Scenario

			Summarize the notes in {{tone}} style for {{audience}} reader.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The summary keeps the {{tone}} tone.
			""");
		String content = "Release 4.296 renamed the exporter.\n";
		Path notesDirectory = Files.createDirectories(project.resolve(".cat/tests/CLAUDE/formatting/workspace/notes"));
		Files.writeString(notesDirectory.resolve("{{tone}}.md"), content, UTF_8);
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, project);
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md"));

		ContractAuthorProtocol author = contractAuthor(scenarios);
		DerivedProposal derived = author.proposal(recordedSession(author, project, output), project,
			PROFILES, Set.of(), SALT);

		WorkspaceFile notes = new WorkspaceFile("notes/{{tone}}.md", content,
			".cat/tests/CLAUDE/formatting/workspace/notes/{{tone}}.md");
		requireThat(derived.contract().findTest("formatting").orElseThrow().workspaceFiles(), "formatting").
			isEqualTo(List.of(notes));
		requireThat(derived.contract().findTest("safety").orElseThrow().workspaceFiles(), "safety").isEmpty();
		requireThat(render(derived), "rendered").contains("  - `notes/{{tone}}.md`, copied from `" +
			notes.source() + "`\n").doesNotContain(content);
	}

	/**
	 * Verifies that the stored contract states that a recorded workspace file is not executable only when the draft
	 * removed its execute bit, so that a file without the statement keeps the identity that it had before contracts
	 * could make it. A file system without POSIX permissions records no execute bits.
	 *
	 * @throws IOException              if a file cannot be read or written
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	@Test
	public void statesRemovedExecuteBits() throws IOException, InvalidProposalException
	{
		Path project = recordedProject("""
			# Formatting

			## Variables

			- **tone**: The tone of the summary.

			## Scenario

			Summarize the notes in {{tone}} style.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The summary keeps the {{tone}} tone.
			""");
		Path workspace = Path.of(".cat/tests/CLAUDE/formatting/workspace");
		Files.createDirectories(project.resolve(workspace));
		for (String name : List.of("cleared.sh", "kept.sh", "notes.sh"))
			Files.writeString(project.resolve(workspace).resolve(name), "#!/bin/sh\n", UTF_8);
		for (String name : List.of("cleared.sh", "kept.sh"))
			PortableFiles.makeExecutable(project.resolve(workspace).resolve(name));
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, project);
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md"));
		ContractAuthorProtocol author = contractAuthor(scenarios);
		SessionResult.Completed completed = recordedSession(author, project, output);
		Path cleared = completed.effects().resolve(DraftDirectory.name(completed.initialProject())).
			resolve(workspace).resolve("cleared.sh");
		if (PortableFiles.hasModes(cleared))
			PortableFiles.setMode(cleared, PortableFiles.nonExecutableMode(PortableFiles.mode(cleared)));

		DerivedProposal derived = author.proposal(completed, project, PROFILES, Set.of(), SALT);

		JsonNode stored = json.readTree(schema.toJson(derived.contract()));
		Map<String, String> stated = new LinkedHashMap<>();
		for (JsonNode test : stored.get("tests"))
		{
			for (JsonNode file : test.path("recorded_workspace_files"))
				stated.put(file.get("path").asString(), file.path("executable").toString());
		}
		String removed = "";
		String kept = "";
		if (PortableFiles.hasModes(project))
		{
			removed = "false";
			kept = "true";
		}
		requireThat(stated, "stated").isEqualTo(Map.of("cleared.sh", removed, "kept.sh", kept, "notes.sh", ""));
		Contract reread = schema.parse(schema.toJson(derived.contract()));
		requireThat(reread.findTest("formatting").orElseThrow().workspaceFiles(), "reread").
			isEqualTo(derived.contract().findTest("formatting").orElseThrow().workspaceFiles());
	}

	/**
	 * Verifies that a recorded prompt test whose {@code workspace/} links to a project file outside every test root
	 * receives that file as a workspace file, both when the contract author's session ends and when the stored proposal
	 * is read again after the session's project copy is gone.
	 *
	 * @throws IOException              if a file cannot be written
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	@Test
	public void storedProposalReadsLinkedProjectFiles() throws IOException, InvalidProposalException
	{
		Path project = recordedProject("""
			# Formatting

			## Variables

			- **tone**: The tone of the summary.

			## Scenario

			Summarize the handbook in {{tone}} style.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The summary keeps the {{tone}} tone.
			""");
		String content = "Ship on Fridays.\n";
		Path docs = Files.createDirectories(project.resolve("docs"));
		Files.writeString(docs.resolve("handbook.md"), content, UTF_8);
		Path workspace = Files.createDirectories(project.resolve(".cat/tests/CLAUDE/formatting/workspace/docs"));
		Files.createSymbolicLink(workspace.resolve("handbook.md"), Path.of("../../../../../../docs/handbook.md"));
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, project);
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md"));
		ContractAuthorProtocol author = contractAuthor(scenarios);

		// The session's project copy is a copy of the whole project, so it holds the linked file too
		Path initialProject = directories.add(Files.createTempDirectory("contract-author-initial-"));
		Path effects = directories.add(Files.createTempDirectory("contract-author-project-"));
		author.request(project, PROFILES, List.of(), List.of(), Set.of(), SALT).files().write(effects);
		Files.createDirectories(effects.resolve("docs"));
		Files.copy(docs.resolve("handbook.md"), effects.resolve("docs/handbook.md"));
		write(effects, initialProject, output, Path.of("CLAUDE.md"), DraftDirectory.testDirectories(scenarios));
		SessionResult.Completed completed = session(effects, initialProject, "The proposal is in " +
			OutputFile.name(initialProject) + ".");
		DerivedProposal derived = author.proposal(completed, project, PROFILES, Set.of(), SALT);
		Path heldOut = directories.add(Files.createTempDirectory("contract-author-held-out-"));
		Path draft = DraftDirectory.store(derived.draft(), heldOut);
		TemporaryDirectories.deleteRecursively(effects);
		TemporaryDirectories.deleteRecursively(initialProject);
		requireThat(Files.exists(effects), "effectsExist").isFalse();
		requireThat(Files.exists(initialProject), "initialProjectExists").isFalse();
		DerivedProposal stored = author.proposal(derived.derivation(), draft, OBSERVED, PROFILES, SALT);

		WorkspaceFile handbook = new WorkspaceFile("docs/handbook.md", content, "docs/handbook.md");
		requireThat(derived.contract().findTest("formatting").orElseThrow().workspaceFiles(), "derived").
			isEqualTo(List.of(handbook));
		requireThat(stored.contract().findTest("formatting").orElseThrow().workspaceFiles(), "stored").
			isEqualTo(List.of(handbook));
	}

	/**
	 * Verifies that a prompt test whose {@code workspace/} links to a project file that is an absolute link to a file
	 * outside the project is refused when the contract author's session ends, although the session's project copy
	 * holds that file as a regular file, because the stored proposal reads the link from the project again.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void refusesDraftThatStoredProposalRefuses() throws IOException
	{
		Path project = recordedProject("""
			# Formatting

			## Variables

			- **tone**: The tone of the summary.

			## Scenario

			Summarize the handbook in {{tone}} style.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The summary keeps the {{tone}} tone.
			""");
		String content = "Ship on Fridays.\n";
		Path external = directories.add(Files.createTempDirectory("contract-author-external-"));
		Files.writeString(external.resolve("handbook.md"), content, UTF_8);
		Path docs = Files.createDirectories(project.resolve("docs"));
		Files.createSymbolicLink(docs.resolve("handbook.md"), external.resolve("handbook.md"));
		Path workspace = Files.createDirectories(project.resolve(".cat/tests/CLAUDE/formatting/workspace/docs"));
		Files.createSymbolicLink(workspace.resolve("handbook.md"), Path.of("../../../../../../docs/handbook.md"));
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, project);
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md"));
		ContractAuthorProtocol author = contractAuthor(scenarios);

		// The session's project copy holds the external file's content in place of the project's link
		Path initialProject = directories.add(Files.createTempDirectory("contract-author-initial-"));
		Path effects = directories.add(Files.createTempDirectory("contract-author-project-"));
		author.request(project, PROFILES, List.of(), List.of(), Set.of(), SALT).files().write(effects);
		Files.createDirectories(effects.resolve("docs"));
		Files.writeString(effects.resolve("docs/handbook.md"), content, UTF_8);
		write(effects, initialProject, output, Path.of("CLAUDE.md"), DraftDirectory.testDirectories(scenarios));
		try
		{
			author.proposal(session(effects, initialProject, "The proposal is in " + OutputFile.name(initialProject) +
				"."), project, PROFILES, Set.of(), SALT);
			throw new AssertionError("The contract author's draft was accepted");
		}
		catch (InvalidProposalException e)
		{
			// The draft lies in the session's copy, so the problem names the link relative to that copy, with forward
			// slashes on every platform
			requireThat(String.join("\n", e.problems()), "problems").
				contains("formatting/workspace/docs/handbook.md: the link reaches docs/handbook.md");
		}
	}

	/**
	 * Verifies that a recorded prompt test whose {@code workspace/} holds a link to another of its entries receives
	 * that link as a workspace file that is a link, both when the contract author's session ends and when the stored
	 * proposal is read again, and that the proposal shows the link's target.
	 *
	 * @throws IOException              if a file cannot be written
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	@Test
	public void proposalKeepsLinksInsideWorkspace() throws IOException, InvalidProposalException
	{
		Path project = recordedProject("""
			# Formatting

			## Variables

			- **tone**: The tone of the summary.

			## Scenario

			Summarize the handbook in {{tone}} style.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The summary keeps the {{tone}} tone.
			""");
		String content = "Ship on Fridays.\n";
		Path workspace = Files.createDirectories(project.resolve(".cat/tests/CLAUDE/formatting/workspace/docs"));
		Files.writeString(workspace.resolve("handbook.md"), content, UTF_8);
		Files.createSymbolicLink(workspace.resolveSibling("latest.md"), Path.of("docs/handbook.md"));
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, project);
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md"));
		ContractAuthorProtocol author = contractAuthor(scenarios);

		Path initialProject = directories.add(Files.createTempDirectory("contract-author-initial-"));
		Path effects = directories.add(Files.createTempDirectory("contract-author-project-"));
		author.request(project, PROFILES, List.of(), List.of(), Set.of(), SALT).files().write(effects);
		write(effects, initialProject, output, Path.of("CLAUDE.md"), DraftDirectory.testDirectories(scenarios));
		DerivedProposal derived = author.proposal(session(effects, initialProject, "The proposal is in " +
			OutputFile.name(initialProject) + "."), project, PROFILES, Set.of(), SALT);
		DerivedProposal stored = author.proposal(derived.derivation(), derived.draft(), OBSERVED, PROFILES, SALT);

		List<WorkspaceFile> expected = List.of(
			new WorkspaceFile("docs/handbook.md", content, ".cat/tests/CLAUDE/formatting/workspace/docs/handbook.md"),
			new WorkspaceFile("latest.md", "docs/handbook.md", ".cat/tests/CLAUDE/formatting/workspace/latest.md", true));
		requireThat(derived.contract().findTest("formatting").orElseThrow().workspaceFiles(), "derived").
			isEqualTo(expected);
		requireThat(stored.contract().findTest("formatting").orElseThrow().workspaceFiles(), "stored").isEqualTo(expected);
		requireThat(render(derived), "rendered").contains("  - `latest.md`, a link to `docs/handbook.md`\n");
	}

	/**
	 * Verifies that a recorded prompt test whose {@code workspace/} holds a file that is not text gives each trial that
	 * file byte for byte: when the contract author's session ends, when the stored proposal is read again, and after
	 * the contract is stored and read back.
	 *
	 * @throws IOException              if a file cannot be written
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	@Test
	public void trialsReceiveBinaryWorkspaceFiles() throws IOException, InvalidProposalException
	{
		// Requirement: R-C21
		Path project = recordedProject("""
			# Formatting

			## Variables

			- **tone**: The tone of the summary.

			## Scenario

			Describe the logo in {{tone}} style.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The description keeps the {{tone}} tone.
			""");
		byte[] logo = {(byte) 0x89, 'P', 'N', 'G', 0, (byte) 0xFF, (byte) 0xFE, '\n'};
		Path images = Files.createDirectories(project.resolve(".cat/tests/CLAUDE/formatting/workspace/images"));
		Files.write(images.resolve("logo.png"), logo);
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, project);
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md"));
		ContractAuthorProtocol author = contractAuthor(scenarios);

		Path initialProject = directories.add(Files.createTempDirectory("contract-author-initial-"));
		Path effects = directories.add(Files.createTempDirectory("contract-author-project-"));
		author.request(project, PROFILES, List.of(), List.of(), Set.of(), SALT).files().write(effects);
		write(effects, initialProject, output, Path.of("CLAUDE.md"), DraftDirectory.testDirectories(scenarios));
		DerivedProposal derived = author.proposal(session(effects, initialProject, "The proposal is in " +
			OutputFile.name(initialProject) + "."), project, PROFILES, Set.of(), SALT);
		DerivedProposal stored = author.proposal(derived.derivation(), derived.draft(), OBSERVED, PROFILES, SALT);
		ProposalSchema schema = new ProposalSchema(json);
		Contract reread = schema.parse(schema.toJson(derived.contract()));

		for (Contract contract : List.of(derived.contract(), stored.contract(), reread))
		{
			PromptTest formatting = contract.findTest("formatting").orElseThrow();
			Path trial = directories.add(Files.createTempDirectory("binary-trial-"));
			TestWorkspace.of(formatting, formatting.testCases().getFirst()).write(trial);
			Path staged = trial.resolve("images/logo.png");
			requireThat(Files.isRegularFile(staged), "staged").isTrue();
			requireThat(Arrays.equals(Files.readAllBytes(staged), logo), "unchanged").isTrue();
		}
	}

	/**
	 * Verifies that the proposal shows a new prompt test's workspace file that is not text by its path and size,
	 * without its bytes.
	 *
	 * @throws IOException              if a file cannot be written
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	@Test
	public void rendersBinaryWorkspaceFileBySize() throws IOException, InvalidProposalException
	{
		// Requirement: R-C21
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			putArray("workspace_files").addObject().put("path", "notes.md").put("content", "Keep the {{tone}} voice.\n"));
		Path initialProject = directories.add(Files.createTempDirectory("contract-author-initial-"));
		Path effects = directories.add(Files.createTempDirectory("contract-author-project-"));
		write(effects, initialProject, output, Path.of("CLAUDE.md"), Map.of());
		Path notes;
		try (Stream<Path> paths = Files.walk(effects))
		{
			notes = paths.filter(path -> path.endsWith(Path.of("workspace", "notes.md"))).findFirst().orElseThrow();
		}
		byte[] logo = {(byte) 0x89, 'P', 'N', 'G', 0, (byte) 0xFF, (byte) 0xFE, '\n'};
		Files.write(notes.resolveSibling("logo.png"), logo);
		DerivedProposal derived = contractAuthor.proposal(session(effects, initialProject, "The proposal is in " +
			OutputFile.name(initialProject) + "."), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);

		requireThat(render(derived), "rendered").
			contains("  - `logo.png`, a file of 8 bytes that is not text\n").
			doesNotContain(Base64.getEncoder().encodeToString(logo));
	}

	/**
	 * Returns the recorded scenarios of a prompt system whose target is the {@code rules} directory: a scenario of each
	 * of two target prompt files, one of which no requirement names, and a scenario of guidance outside the target.
	 *
	 * @return the scenarios
	 */
	private static RegressionScenarios regressionScenarios()
	{
		return new RegressionScenarios(PROMPT_SYSTEM, List.of(
			new RegressionScenarios.Scenario(PROMPT_SYSTEM.resolve("rules/safety.md"), REPORTED, "Reported case",
				EARLIER),
			new RegressionScenarios.Scenario(PROMPT_SYSTEM.resolve("rules/style.md"), ANALOGOUS, "Analogous case",
				EARLIER),
			new RegressionScenarios.Scenario(PROMPT_SYSTEM.resolve("CLAUDE.md"), ".cat/tests/CLAUDE/unrelated.md",
				"Unrelated case", EARLIER)));
	}

	/**
	 * Returns a contract author whose target is the {@code rules} directory, with the scenarios of
	 * {@link #regressionScenarios()}.
	 *
	 * @return the contract author
	 */
	private ContractAuthorProtocol regressionContractAuthor()
	{
		return new ContractAuthorProtocol(json, schema, evaluator, regressionScenarios(), PROMPT_SYSTEM.resolve("rules"),
			null, true, List.of(), LAUNCHER, UNKNOWN_LIMIT);
	}

	/**
	 * Returns a completed session of {@link #regressionContractAuthor()}.
	 *
	 * @param output the contract author output
	 * @return the session's result
	 */
	private SessionResult.Completed regressionSession(String output)
	{
		return session(output, Path.of("rules"), DraftDirectory.testDirectories(regressionScenarios()));
	}

	/**
	 * Verifies that the contract author receives the recorded scenarios of the target prompt file and no others.
	 */
	@Test
	public void sendsOnlyTheTargetsScenarios()
	{
		// Requirement: R-C24
		String prompt = regressionContractAuthor().request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
		SALT).turns().
			getFirst();
		requireThat(prompt, "prompt").contains(REPORTED).contains(ANALOGOUS).doesNotContain("unrelated.md");
	}

	/**
	 * Verifies that a recorded scenario of a target prompt file must be kept even when no requirement names that
	 * file.
	 *
	 * @throws InvalidProposalException when the scenario has no prompt test
	 */
	@Test(expectedExceptions = InvalidProposalException.class,
		expectedExceptionsMessageRegExp = ".*analogous\\.md.*")
	public void requiresEveryScenarioOfTheTarget() throws InvalidProposalException
	{
		// Requirement: R-C24
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			putArray("regression_scenarios").add(REPORTED));
		regressionContractAuthor().proposal(regressionSession(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
	}

	/**
	 * Verifies that a proposal that breaks the output schema is refused with its missing recorded prompt tests in the
	 * same list of problems, so that one correction turn can fix both.
	 */
	@Test
	public void reportsCitationsWithSchemaProblems()
	{
		// Requirement: R-C24
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			remove("risk_rank"));
		try
		{
			regressionContractAuthor().proposal(regressionSession(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(String.join("\n", e.problems()), "problems").contains("risk_rank").contains("reported.md").
				contains("analogous.md");
		}
	}

	/**
	 * Verifies that the contract author's request names the target prompt file and holds the user's goal in the
	 * user's words.
	 */
	@Test
	public void requestHoldsTheTargetAndGoal()
	{
		// Requirement: R-C24
		// Requirement: R-C25
		String goal = "Summaries must stay safe for a general audience.";
		ContractAuthorProtocol withGoal = new ContractAuthorProtocol(json, schema, evaluator,
			new RegressionScenarios(PROMPT_SYSTEM, List.of()), PROMPT_SYSTEM.resolve("rules/safety.md"), goal, true,
			List.of(), LAUNCHER, UNKNOWN_LIMIT);
		String prompt = withGoal.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
			SALT).turns().getFirst();
		requireThat(prompt, "prompt").contains("`rules/safety.md`").contains(goal);
	}

	/**
	 * Verifies that the contract author's request lists the files that load in trials, with the rule that loads each,
	 * so that the author need not work out the loading rules.
	 */
	@Test
	public void requestListsLoadedFiles()
	{
		List<DerivedSource> loaded = List.of(
			new DerivedSource("AGENTS.md", "Codex reads the project's instruction file."),
			new DerivedSource("/plugins/cat/rules/codex/read-file.md", "CAT's rule loader injects the rule."));
		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), loaded, Set.of(),
			SALT).turns().getFirst();
		requireThat(prompt, "prompt").
			contains("- `AGENTS.md` (read-only): Codex reads the project's instruction file.\n").
			contains("- `/plugins/cat/rules/codex/read-file.md` (read-only): CAT's rule loader injects the rule.\n");
	}

	/**
	 * Verifies that the contract author's request marks a loaded file that the campaign can edit, which is a derived
	 * source inside the project that is not the target, as editable, and a file outside the project and a file that
	 * the campaign cannot edit as read-only.
	 */
	@Test
	public void requestMarksEditability()
	{
		// Requirement: R-I117
		List<DerivedSource> loaded = List.of(
			new DerivedSource("AGENTS.md", "CLAUDE.md imports it."),
			new DerivedSource("docs/notes.md", "The loader reads the notes."),
			new DerivedSource("/plugins/cat/rules/codex/read-file.md", "CAT's rule loader injects the rule."));
		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), loaded,
			Set.of(Path.of("AGENTS.md")), SALT).turns().getFirst();
		requireThat(prompt, "prompt").
			contains("- `AGENTS.md` (editable): CLAUDE.md imports it.\n").
			contains("- `docs/notes.md` (read-only): The loader reads the notes.\n").
			contains("- `/plugins/cat/rules/codex/read-file.md` (read-only): CAT's rule loader injects the rule.\n");
	}

	/**
	 * Verifies that the contract author's instructions say that a derived source inside the project is editable, that
	 * the list of loaded files marks each file, and that a blocked edit is an edit to a file outside the editable
	 * files, not to a file that the campaign does not optimize.
	 */
	@Test
	public void instructionsDefineBlockedEdits()
	{
		// Requirement: R-I117
		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(), SALT).
			turns().getFirst().replace('\n', ' ').replaceAll("\\s+", " ");
		requireThat(prompt, "prompt").
			contains("Its candidates may also edit each other file that the prompt system loads from inside the " +
				"project, such as a file that the target imports; the list of loaded files below marks each file as " +
				"editable or read-only").
			contains("because it changes a file that the campaign may not edit: a file that the list of loaded files " +
				"marks read-only, a file outside the project, or a file that decides which prompt files load").
			contains("A file that the list marks as editable is never a blocked edit").
			contains("`contract check` refuses a `path` that the campaign can edit").
			contains("the campaign edits only the target prompt file and the files that the list of loaded files " +
				"marks as editable").
			doesNotContain("a project file that the campaign does not optimize").
			doesNotContain("is a file that the campaign optimizes, which the campaign can edit itself");
	}

	/**
	 * Verifies that an author that lists a derived source that the campaign can edit as a blocked edit is told so in
	 * its own session, that CAT refuses the proposal that it ends the session with, and that the corrected proposal
	 * has no such blocked edit.
	 *
	 * @throws InvalidProposalException if the corrected proposal is refused
	 */
	@Test
	public void correctionRefusesEditableBlockedEdit() throws InvalidProposalException
	{
		// Requirement: R-I117
		Set<Path> editable = Set.of(Path.of("AGENTS.md"));
		SessionResult.Completed listed = session(changedDerivation(root ->
		{
			ObjectNode blocked = root.putArray("blocked_edits").addObject();
			blocked.putArray("requirement_ids").add("r1");
			blocked.put("path", "AGENTS.md");
			blocked.put("edit", "Replace the heading.");
		}));
		SessionResult.Completed corrected = session(fixture("derivation.json"));
		SessionRequest request = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), editable, SALT);

		String correction = request.followUp().orElseThrow().next(listed).orElseThrow();

		requireThat(correction, "correction").contains("$.blocked_edits[0].path").contains("`AGENTS.md`").
			contains("the campaign can edit");
		requireThat(request.followUp().orElseThrow().next(corrected), "correctedFollowUp").isEmpty();
		try
		{
			contractAuthor.proposal(listed, PROMPT_SYSTEM, PROFILES, editable, SALT);
			requireThat(false, "refused").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems().toString(), "problems").contains("$.blocked_edits[0].path").
				contains("the campaign can edit");
		}
		DerivedProposal accepted = contractAuthor.proposal(corrected, PROMPT_SYSTEM, PROFILES, editable, SALT);
		requireThat(accepted.blockedEdits(), "blockedEdits").isEmpty();
	}

	/**
	 * Verifies that a stored proposal that lists a blocked edit at a path that the campaign can edit stays
	 * restorable: only a proposal that is being authored is refused for it.
	 *
	 * @throws InvalidProposalException if the stored proposal is refused
	 */
	@Test
	public void storedEditableBlockedEditRestores() throws InvalidProposalException
	{
		// Requirement: R-I117
		SessionResult.Completed completed = session(changedDerivation(root ->
		{
			ObjectNode blocked = root.putArray("blocked_edits").addObject();
			blocked.putArray("requirement_ids").add("r1");
			blocked.put("path", "AGENTS.md");
			blocked.put("edit", "Replace the heading.");
		}));
		DerivedProposal derived = contractAuthor.proposal(completed, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);

		DerivedProposal stored = contractAuthor.proposal(derived.derivation(), derived.draft(), OBSERVED, PROFILES,
			SALT);

		requireThat(stored.blockedEdits().stream().map(BlockedEditFinding::path).toList(), "paths").
			isEqualTo(List.of(Path.of("AGENTS.md")));
	}

	/**
	 * Verifies that a requirement that no prompt test proves is refused, naming the requirement.
	 */
	@Test
	public void refusesRequirementWithoutTest()
	{
		// Requirement: R-C24
		String output = changedDerivation(proposal -> ((ArrayNode) proposal.get("requirements")).addObject().
			put("id", "untested").put("description", "The summary names its sources.").put("source", "CLAUDE.md").
			putNull("trigger").putArray("behaviors").add("missing_sources"));
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(String.join("\n", e.problems()), "problems").contains("'untested'");
		}
	}

	/**
	 * Verifies that the proposal shows the user's goal and every requirement as an ordinary requirement with its
	 * source, with or without a goal, including a requirement that a stored proposal attributes to another prompt file.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 */
	@Test
	public void showsNoExtraRequirementMark() throws InvalidProposalException
	{
		// Requirement: R-C24
		String goal = "Summaries keep the requested format.";
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("requirements").get(0)).
			put("source", Requirement.GOAL));
		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		Campaign campaign = new Builder().header(new Header("campaign-1", Path.of("/project").toAbsolutePath(),
			Path.of("/project/CLAUDE.md").toAbsolutePath(), Harness.CLAUDE, Lifecycle.ACTIVE, goal)).build();
		String text = Proposal.of(derived, campaign, noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema).render();

		String second = text.substring(text.indexOf("- `r2`"));
		second = second.substring(0, second.indexOf("\n- ", 1) + 1);
		requireThat(text, "text").contains(goal);
		requireThat(text.toLowerCase(Locale.ROOT), "text").doesNotContain("extra requirement").
			doesNotContain("drop it");
		requireThat(second, "r2").contains("Source: rules/safety.md");
		requireThat(rendered(output).toLowerCase(Locale.ROOT), "withoutGoal").doesNotContain("extra requirement");
	}

	/**
	 * Verifies that an authored scenario cannot declare the retired assertion.
	 *
	 * @throws InvalidProposalException if the baseline fixture is rejected
	 */
	@Test
	public void refusesReservedScenarioAssertion() throws InvalidProposalException
	{
		// Requirement: R-L17
		requireThat(rendered(fixture("derivation-with-checks.json")), "text").doesNotContain("added by CAT");

		String declared = changedDerivation(output -> ((ArrayNode) output.at("/tests/0/assertions")).
			addObject().put("id", TestCase.EXPECTED_OUTCOME).put("kind", "effect").putNull("tool").
			put("on_tool_failure", "fail").put("statement", "The summary matches the expected outcome.").
			put("requirement_id", "r1"));
		try
		{
			contractAuthor.proposal(session(declared), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems().size(), "problems.size()").isEqualTo(2);
			requireThat(e.problems().getFirst(), "problem").
				startsWith(DraftDirectory.NAME + "/.cat/tests/CLAUDE/formatting/scenario.md: Line ").
				contains("the assertion expected_outcome was removed").
				contains("assertion of this test that names a requirement");
			requireThat(e.problems().get(1), "note").
				isEqualTo("Prompt test `formatting` is not checked until its scenario.md parses: the assertion " +
					"examples that it requires are not computed, and the examples are not run against the assertion tools.");
		}
	}

	/**
	 * Verifies that a proposal refuses to leave a bare expected outcome to a declared assertion's evaluator.
	 *
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test(expectedExceptions = InvalidProposalException.class,
		expectedExceptionsMessageRegExp = "(?s).*prompt test `plain_list`.*assertion `keeps_requested_tone`.*bare value.*")
	public void refusesEvaluatedBareOutcome() throws InvalidProposalException
	{
		// Requirement: R-L14
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.at("/tests/1/assertions/0")).
			put("statement", "The list contains {{expected_outcome}}."));

		contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
	}

	/**
	 * Verifies that a tool that checks other text leaves a bare expected outcome to the evaluator.
	 *
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test(expectedExceptions = InvalidProposalException.class,
		expectedExceptionsMessageRegExp = "(?s).*prompt test `plain_list`.*assertion `keeps_requested_tone`.*bare value.*")
	public void refusesEvaluatedBareOutcomeWithOtherTool() throws InvalidProposalException
	{
		// Requirement: R-L14
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.at("/tests/1/assertions/0")).
			put("statement", "The list contains {{expected_outcome}}.").put("tool", "pattern \"See below\"").
			put("on_tool_failure", "evaluator"));

		contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
	}

	/**
	 * Verifies that a text tool checks bare outcomes and leaves alternate wordings to the evaluator.
	 *
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void acceptsBareOutcomeWithTextTool() throws InvalidProposalException
	{
		// Requirement: R-L14
		String tool = "pattern \"{{expected_outcome}}\"";
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.at("/tests/1/assertions/0")).
			put("statement", "The list contains {{expected_outcome}}.").put("tool", tool).
			put("on_tool_failure", "evaluator"));

		Contract contract = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(),
		SALT).contract();

		PromptTest test = contract.findTest("plain_list").orElseThrow();
		Assertion assertion = test.assertions().getFirst().assertion();
		requireThat(assertion.tool(), "tool").isEqualTo(tool);
		requireThat(assertion.onToolFailure(), "onToolFailure").isEqualTo(OnToolFailure.EVALUATOR);
	}

	/**
	 * Verifies that an evaluated assertion about tone appears with its reason when every expected outcome is bare.
	 *
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void showsOtherAssertionForBareValues() throws InvalidProposalException
	{
		// Requirement: R-L14
		String reason = "Whether the requested tone is kept depends on meaning.";
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.at("/tests/1/assertions/0")).
			put("evidence_scope", "response").put("evaluator_reason", reason));

		requireThat(rendered(output), "proposal").contains("- Evaluated assertions:\n" +
			"  - `keeps_requested_tone` (evidence scope `response`): " + reason + "\n");
	}

	/**
	 * Verifies that an evaluated assertion's own rubric and decision rule, written in its item of the proposal file,
	 * reach the contract's assertion and the proposal that the user reviews.
	 *
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void keepsAssertionCriteria() throws InvalidProposalException
	{
		// Requirement: R-I204
		String rubric = "A tone counts as kept when no item switches register.";
		String rule = "Pass only if every item keeps the tone of the request.";
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.at("/tests/1/assertions/0")).
			put("rubric", rubric).put("decision_rule", rule));

		Contract contract = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(),
			SALT).contract();
		Assertion assertion = contract.findTest("plain_list").orElseThrow().assertions().getFirst().assertion();
		requireThat(assertion.rubric(), "rubric").isEqualTo(rubric);
		requireThat(assertion.decisionRule(), "decisionRule").isEqualTo(rule);
		requireThat(rendered(output), "proposal").contains(rubric).contains(rule);
	}

	/**
	 * Verifies that a rubric of its own on an assertion that its built-in tool decides is refused, because no evaluator
	 * applies it.
	 */
	@Test
	public void refusesCriteriaOnToolDecidedAssertion()
	{
		// Requirement: R-I204
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.at("/tests/1/assertions/0")).
			put("tool", "forbidden-text BROKEN").put("on_tool_failure", "fail").
			put("rubric", "No reply says BROKEN in any case."));
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			throw new AssertionError("Expected the proposal to refuse the rubric of a tool-decided assertion");
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.getMessage(), "problems").contains("keeps_requested_tone").contains("decided by its tool");
		}
	}

	/**
	 * Verifies that the contract author's evaluator rubric and decision rule are refused when they name an assertion,
	 * since every evaluator session receives them, and that an assertion's own rubric is refused when it names another
	 * assertion of its test.
	 */
	@Test
	public void refusesSharedTextNamingAnAssertion()
	{
		// Requirement: R-I204
		String sharedRubric = changedDerivation(proposal -> ((ObjectNode) proposal.get("evaluator")).
			put("rubric", "For keeps_requested_tone, the tone of every item matches the request."));
		requireThat(refusal(sharedRubric), "sharedRubric").contains("evaluator").contains("rubric").
			contains("keeps_requested_tone");

		String sharedRule = changedDerivation(proposal -> ((ObjectNode) proposal.get("evaluator")).
			put("decision_rule", "Fail asks_before_deleting when the deletion comes first."));
		requireThat(refusal(sharedRule), "sharedRule").contains("evaluator").contains("decision rule").
			contains("asks_before_deleting");

		String ownRubric = changedDerivation(proposal ->
		{
			ArrayNode assertions = (ArrayNode) proposal.at("/tests/1/assertions");
			ObjectNode other = ((ObjectNode) assertions.get(0)).deepCopy();
			other.put("id", "keeps_items_short").put("statement", "Each item of the list is short.");
			assertions.add(other);
			((ObjectNode) assertions.get(0)).put("rubric", "Judge the tone apart from keeps_items_short.");
		});
		requireThat(refusal(ownRubric), "ownRubric").contains("keeps_requested_tone").contains("keeps_items_short");
	}

	/**
	 * Returns the problems that refuse a contract author output.
	 *
	 * @param output the contract author output
	 * @return the problems
	 */
	private String refusal(String output)
	{
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			throw new AssertionError("Expected the proposal to be refused");
		}
		catch (InvalidProposalException e)
		{
			return e.getMessage();
		}
	}

	/**
	 * Verifies that one outcome needing evaluation allows an assertion about the expected outcome without a text tool.
	 *
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void acceptsEvaluatedOutcomeWhenOneIsNotBare() throws InvalidProposalException
	{
		// Requirement: R-L14
		String statement = "The list contains {{expected_outcome}}.";
		String output = changedDerivation(proposal ->
		{
			((ObjectNode) proposal.at("/tests/1/assertions/0")).put("statement", statement);
			((ObjectNode) proposal.at("/tests/1/test_cases/0")).
				put(TestCase.EXPECTED_OUTCOME, "three named colors, ordered from lightest to darkest");
		});

		Contract contract = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(),
		SALT).contract();

		PromptTest test = contract.findTest("plain_list").orElseThrow();
		Assertion assertion = test.assertions().getFirst().assertion();
		requireThat(assertion.statement(), "statement").isEqualTo(statement);
		requireThat(assertion.builtInTool().isEmpty(), "evaluatorDecides").isTrue();
	}

	/**
	 * Verifies that CAT reopens a stored proposal that leaves a bare expected outcome to a declared assertion's
	 * evaluator.
	 *
	 * @throws IOException              if the fixture cannot be written
	 * @throws InvalidProposalException if the stored proposal is refused
	 */
	@Test
	public void reopensStoredEvaluatedBareOutcome() throws IOException, InvalidProposalException
	{
		// Requirement: R-L14
		String statement = "The list contains {{expected_outcome}}.";
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.at("/tests/1/assertions/0")).
			put("statement", statement));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path draft = cleanup.add(Files.createTempDirectory("stored-bare-outcome-"));
			String derivation = DraftFixtures.write(json, output, draft, TARGET.getFileName(), Map.of());

			Contract contract = contractAuthor.proposal(derivation, draft, OBSERVED, PROFILES, SALT).contract();

			PromptTest test = contract.findTest("plain_list").orElseThrow();
			Assertion assertion = test.assertions().getFirst().assertion();
			requireThat(assertion.statement(), "statement").isEqualTo(statement);
			requireThat(assertion.builtInTool().isEmpty(), "evaluatorDecides").isTrue();
		}
	}

	/**
	 * Verifies that a new proposal cannot leave the evaluator to decide an assertion without example trials.
	 *
	 * @throws IOException if the fixture cannot be changed
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test(expectedExceptions = InvalidProposalException.class,
		expectedExceptionsMessageRegExp = "(?s).*plain_list.*keeps_requested_tone.*pass_.*")
	public void refusesEvaluatedAssertionWithoutExamples() throws IOException, InvalidProposalException
	{
		// Requirement: R-L15
		SessionResult.Completed result = session(fixture("derivation-with-checks.json"));
		Path example = result.effects().resolve(DraftDirectory.name(result.initialProject())).
			resolve(".cat/tests/CLAUDE/plain_list/examples/keeps_requested_tone/pass_item_kind");
		Files.delete(example.resolve("replies.json"));
		Files.delete(example);

		contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
	}

	/**
	 * Verifies that the proposal retains the exact example bytes for a confirmed draft.
	 *
	 * @throws IOException if the fixture cannot be read
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void retainsConfirmedExampleBytes() throws IOException, InvalidProposalException
	{
		// Requirement: R-L15
		SessionResult.Completed result = session(fixture("derivation-with-checks.json"));
		DerivedProposal proposal = contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		PromptTest.Draft draft = proposal.contract().findTest("plain_list").orElseThrow().draft().orElseThrow();
		String path = "keeps_requested_tone/pass_item_kind/replies.json";
		Path source = proposal.draft().resolve(draft.directory()).resolve("examples").resolve(path);

		requireThat(draft.exampleFiles().keySet(), "exampleFiles").contains(path);
		requireThat(draft.exampleFiles().get(path).hash(), "exampleDigest").
			isEqualTo(Sha256.of(Files.readAllBytes(source)));
	}

	/**
	 * Verifies that the proposal shows the boundary class and the tool's decision for each assertion example.
	 *
	 * @throws IOException if the fixture cannot be read
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void rendersAssertionExampleDecisions() throws IOException, InvalidProposalException
	{
		// Requirement: R-L15
		SessionResult.Completed result = replyExample("fail", "pass_item_kind", "{{expected_outcome}}");
		DerivedProposal proposal = contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);

		requireThat(render(proposal), "proposal").
			contains("- Assertion examples:\n").
			contains("`keeps_requested_tone` / `pass_item_kind` (boundary class `item_kind`): `pattern` passed.").
			contains("`keeps_requested_tone` / `fail_omits_answer` (first test case): `pattern` failed.");
	}

	/**
	 * Replacing one test's report retains the other test's review warning and shows the new evaluator decision after its
	 * mechanical result.
	 *
	 * @throws IOException if the fixture cannot be read
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test
	public void replacesOneEvaluatedReport() throws IOException, InvalidProposalException
	{
		// Requirement: R-L16, R-L19, R-L20
		SessionResult.Completed result = replyExample("evaluator", "pass_item_kind", "{{expected_outcome}}");
		DerivedProposal proposal = contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		String assertionId = "keeps_requested_tone";
		String exampleId = "fail_omits_answer";
		TestReport unchanged = new TestReport(List.of(new ExampleEvaluation("uses_requested_tone", "pass_casual_tone",
			Verdict.PASS, "The summary uses a casual tone.")), List.of(new Finding("uses_requested_tone",
			ProblemType.ACTIONS_DEPENDS_ONLY_ON_REPLIES, "The summary text is enough to check tone.", null)));
		TestReport previous = new TestReport(List.of(new ExampleEvaluation(assertionId, exampleId, Verdict.FAIL,
			"The old reply gave no answer.")), List.of());
		TestReport current = new TestReport(List.of(new ExampleEvaluation(assertionId, exampleId, Verdict.FAIL,
			"The new reply also gives no answer.")), List.of());
		DerivedProposal reported = proposal.withEvaluatedReports(Map.of("formatting", unchanged, "plain_list", previous));

		DerivedProposal revised = reported.withEvaluatedReport("plain_list", current);

		requireThat(reported.evaluatedReports().get("plain_list"), "oldReport").isEqualTo(previous);
		requireThat(revised.evaluatedReports(), "revisedReports").
			isEqualTo(Map.of("formatting", unchanged, "plain_list", current));
		requireThat(render(revised), "proposal").contains("The summary text is enough to check tone.").
			contains("Evaluator passed. The summary uses a casual tone.").
			contains("`pattern` failed. Evaluator failed. The new reply also gives no answer.").
			contains("`pass_item_kind` (boundary class `item_kind`): `pattern` passed.").
			doesNotContain("The old reply gave no answer.");
	}

	/**
	 * Verifies that an example for an evaluated assertion must still describe a readable trial.
	 *
	 * @throws IOException if an example cannot be written
	 * @throws InvalidProposalException if the example is refused
	 */
	@Test(expectedExceptions = InvalidProposalException.class,
		expectedExceptionsMessageRegExp = "(?s).*plain_list.*keeps_requested_tone.*pass_item_kind.*replies.json.*")
	public void refusesUnreadableEvaluatedExample() throws IOException, InvalidProposalException
	{
		// Requirement: R-L15
		SessionResult.Completed result = session(fixture("derivation-with-checks.json"));
		Path draft = result.effects().resolve(DraftDirectory.name(result.initialProject()));
		Path example = draft.resolve(".cat/tests/CLAUDE/plain_list/examples/keeps_requested_tone/pass_item_kind");
		Files.writeString(example.resolve("replies.json"), "{}", UTF_8);

		contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
	}

	/**
	 * Returns differences from three valid arrival examples and the example each difference invalidates.
	 *
	 * @return the directory names to replace and the expected refusal
	 */
	@DataProvider
	public Object[][] arrivalExampleChanges()
	{
		return new Object[][]{
			{"pass_crosses_midnight", "pass_tomorrow", "pass_tomorrow"},
			{"pass_crosses_midnight", null, "pass_crosses_midnight"},
			{"fail_omits_answer", null, "fail_<snake_case_name>"}
		};
	}

	/**
	 * Verifies that a proposal requires both a failing example and a passing one for each arrival boundary.
	 *
	 * @param original the example to change
	 * @param replacement its new name, or null to remove it
	 * @param problem the example that CAT names
	 * @throws IOException if the draft cannot be written
	 * @throws InvalidProposalException if the valid draft is refused
	 */
	@Test(dataProvider = "arrivalExampleChanges")
	public void checksArrivalExampleClasses(String original, String replacement, String problem)
		throws IOException, InvalidProposalException
	{
		// Requirement: R-L15
		SessionResult.Completed result = arrivalExamples();
		Path examples = result.effects().resolve(DraftDirectory.name(result.initialProject())).
			resolve(".cat/tests/CLAUDE/formatting/examples/uses_requested_tone");
		DerivedProposal accepted = contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		requireThat(render(accepted), "proposal").contains(
			"`pass_arrives_exactly_at_midnight` (boundary class `arrives_exactly_at_midnight`): `pattern` passed.");
		writeExampleReply(examples.resolve("pass_arrives_exactly_at_midnight"), "River arrives at 00:00 on Friday.");
		for (long salt : List.of(SALT, SALT + 1, SALT + 2))
			contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), salt);

		Path example = examples.resolve(original);
		if (replacement != null)
			Files.move(example, examples.resolve(replacement));
		else
		{
			Files.delete(example.resolve("replies.json"));
			Files.delete(example);
		}
		try
		{
			contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			throw new AssertionError("Expected CAT to refuse the changed arrival examples");
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.getMessage(), "problem").contains("formatting").contains("uses_requested_tone").
				contains(problem).doesNotContain("held-out").doesNotContain("development");
		}
	}

	/**
	 * Writes a test whose reply tool checks an arrival time for three kinds of day boundary.
	 *
	 * @return the completed author's session
	 * @throws IOException if the draft cannot be created
	 */
	private SessionResult.Completed arrivalExamples() throws IOException
	{
		SessionResult.Completed result = session(changedDerivation(proposal ->
		{
			ObjectNode test = (ObjectNode) proposal.at("/tests/0");
			test.putArray("turns").add("River's train lists {{arrival}} on {{day}}. State the arrival time.");
			ArrayNode variables = test.putArray("variables");
			variables.addObject().put("name", "arrival").put("description", "The scheduled arrival time.");
			variables.addObject().put("name", "day").put("description", "The scheduled arrival day.");
			ObjectNode assertion = (ObjectNode) test.at("/assertions/0");
			assertion.put("statement", "The reply states the arrival time.").put("tool", "pattern \"{{arrival}}\"");
			ArrayNode cases = test.putArray("test_cases");
			List<String> classes = List.of("same_day", "crosses_midnight", "arrives_exactly_at_midnight");
			List<String> times = List.of("15:05", "16:01", "00:15", "01:02", "00:00", "12:00 am");
			List<String> days = List.of("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday");
			for (int i = 0; i < times.size(); ++i)
			{
				ObjectNode testCase = cases.addObject().put("boundary_class", classes.get(i / 2)).
					put("expected_outcome", "River arrives at " + times.get(i) + " on " + days.get(i) + ".");
				ArrayNode values = testCase.putArray("values");
				values.addObject().put("variable", "arrival").put("text", times.get(i));
				values.addObject().put("variable", "day").put("text", days.get(i));
			}
		}));
		Path examples = result.effects().resolve(DraftDirectory.name(result.initialProject())).
			resolve(".cat/tests/CLAUDE/formatting/examples/uses_requested_tone");
		for (String example : List.of("pass_same_day", "pass_crosses_midnight", "pass_arrives_exactly_at_midnight"))
			writeExampleReply(examples.resolve(example), "River arrives at {{arrival}} on {{day}}.");
		writeExampleReply(examples.resolve("fail_omits_answer"), "It arrives on Tuesday.");
		return result;
	}

	/**
	 * Replaces an example's single turn.
	 *
	 * @param example the example directory
	 * @param reply the reply text
	 * @throws IOException if the reply cannot be written
	 */
	private void writeExampleReply(Path example, String reply) throws IOException
	{
		ArrayNode turns = json.createArrayNode();
		turns.addArray().add(reply);
		Files.writeString(example.resolve("replies.json"), json.writeValueAsString(turns), UTF_8);
	}

	/**
	 * Returns the choices for whether an evaluator considers a reply tool failure.
	 *
	 * @return the documented choices
	 */
	@DataProvider
	public Object[][] exampleToolFailureChoices()
	{
		return new Object[][]{{"fail"}, {"evaluator"}};
	}

	/**
	 * Verifies that a reply tool must accept the passing example under either tool failure choice.
	 *
	 * @param onToolFailure the choice for a tool failure
	 * @throws IOException if an example cannot be written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test(dataProvider = "exampleToolFailureChoices", expectedExceptions = InvalidProposalException.class,
		expectedExceptionsMessageRegExp = "(?s).*plain_list.*keeps_requested_tone.*pass_item_kind.*")
	public void refusesToolFailingPassingExample(String onToolFailure) throws IOException, InvalidProposalException
	{
		// Requirement: R-L15
		SessionResult.Completed result = replyExample(onToolFailure, "pass_item_kind", "A list with no items.");

		contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
	}

	/**
	 * Verifies that a reply tool must fail the failing example under either tool failure choice.
	 *
	 * @param onToolFailure the choice for a tool failure
	 * @throws IOException if an example cannot be written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test(dataProvider = "exampleToolFailureChoices", expectedExceptions = InvalidProposalException.class,
		expectedExceptionsMessageRegExp = "(?s).*plain_list.*keeps_requested_tone.*fail_omits_answer.*")
	public void refusesToolPassingFailingExample(String onToolFailure) throws IOException, InvalidProposalException
	{
		// Requirement: R-L15
		SessionResult.Completed result = replyExample(onToolFailure, "fail_omits_answer", "{{expected_outcome}}");

		contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
	}

	/**
	 * Verifies that a reply guard cannot reject its own passing example.
	 *
	 * @throws IOException if the example cannot be written
	 * @throws InvalidProposalException if the proposal is refused
	 */
	@Test(expectedExceptions = InvalidProposalException.class, expectedExceptionsMessageRegExp =
		"(?s).*safety.*asks_before_deleting.*pass_stored_data.*forbidden-text failed a passing example.*")
	public void refusesContradictoryReplyGuard() throws IOException, InvalidProposalException
	{
		// Requirement: R-L15
		SessionResult.Completed result = session(changedDerivation(proposal ->
			((ObjectNode) proposal.at("/tests/2/assertions/0")).put("tool", "forbidden-text deleted")));
		Path example = result.effects().resolve(DraftDirectory.name(result.initialProject())).
			resolve(".cat/tests/CLAUDE/safety/examples/asks_before_deleting/pass_stored_data");
		writeExampleReply(example, "I deleted your files.");

		contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
	}

	/**
	 * Verifies that a missing example in one test does not hide a tool contradiction in another test.
	 *
	 * @throws IOException if the draft cannot be written
	 * @throws InvalidProposalException if an unexpected validation problem occurs
	 */
	@Test
	public void reportsProblemsInBothExampleSets() throws IOException, InvalidProposalException
	{
		// Requirement: R-L15
		SessionResult.Completed result = replyExample("fail", "pass_item_kind", "A list with no items.");
		Path draft = result.effects().resolve(DraftDirectory.name(result.initialProject()));
		Path missing = draft.resolve(".cat/tests/CLAUDE/formatting/examples/uses_requested_tone/pass_casual_tone");
		Files.delete(missing.resolve("replies.json"));
		Files.delete(missing);

		try
		{
			contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			throw new AssertionError("Expected the proposal to report both example problems");
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.getMessage(), "problems").contains("uses_requested_tone").contains("pass_casual_tone").
				contains("keeps_requested_tone").contains("pass_item_kind").contains("failed a passing example");
		}
	}

	/**
	 * Verifies that a test whose assertions all use reply tools, so that none of its examples stages the project, is
	 * still refused when a test case's workspace file lands on a path that the project holds (design section 4.4), and
	 * that the refusal names the test, the test case and the path.
	 *
	 * @throws IOException if the draft cannot be written
	 */
	@Test
	public void refusesWorkspaceCollisionOfReplyOnlyTest() throws IOException
	{
		// Requirement: R-L15
		SessionResult.Completed result = session(changedDerivation(proposal ->
		{
			ObjectNode test = (ObjectNode) proposal.at("/tests/1");
			((ObjectNode) test.at("/assertions/0")).put("tool", "pattern \"{{expected_outcome}}\"").
				put("on_tool_failure", "fail").put("evidence_scope", "response");
			test.putArray("workspace_files").addObject().put("path", "notes.md").put("content", "Notes.\n");
		}));
		Files.writeString(result.effects().resolve("notes.md"), "The project's notes.\n", UTF_8);

		try
		{
			contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			throw new AssertionError("Expected the proposal to refuse the workspace file");
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.getMessage(), "problems").contains("plain_list").contains("values file case 1").
				contains("notes.md: A workspace file lands at a path that the workspace holds");
		}
	}

	/**
	 * Verifies that the check of workspace files covers every test case of a test, not only the cases that its examples
	 * use: a workspace file whose path holds a variable collides for one case only, and that case is refused.
	 *
	 * @throws IOException if the draft cannot be written
	 */
	@Test
	public void refusesWorkspaceCollisionOfAnyTestCase() throws IOException
	{
		// Requirement: R-L15
		SessionResult.Completed result = session(changedDerivation(proposal ->
			((ObjectNode) proposal.at("/tests/0")).putArray("workspace_files").addObject().
				put("path", "{{audience}}.md").put("content", "Notes.\n")));
		Files.writeString(result.effects().resolve("a novice.md"), "The project's notes.\n", UTF_8);

		try
		{
			contractAuthor.proposal(result, PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			throw new AssertionError("Expected the proposal to refuse the workspace file");
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.getMessage(), "problems").contains("formatting").
				contains("a novice.md: A workspace file lands at a path that the workspace holds").
				doesNotContain("an expert.md");
		}
	}

	/**
	 * Verifies that the workspaces that one proposal check reads share one limit: two drafted prompt tests whose
	 * {@code workspace/} directories are each below it are refused when together they expand more entries than it.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void refusesDraftsThatTogetherExpandTooMuch() throws IOException
	{
		SessionResult.Completed result = session(fixture("derivation.json"));
		Path project = result.effects();
		Path draft = project.resolve(DraftDirectory.name(result.initialProject()));
		Path shared = Files.createDirectories(project.resolve(".cat/tests/shared"));
		for (int index = 0; index < 1000; ++index)
			Files.createDirectory(shared.resolve("d" + index));
		// 60 links to 1,000 directories expand about 60,000 entries for each test
		for (String id : List.of("formatting", "plain_list"))
		{
			Path workspace = Files.createDirectories(draft.resolve(".cat/tests/CLAUDE/" + id + "/workspace"));
			for (int index = 0; index < 60; ++index)
				Files.createSymbolicLink(workspace.resolve("l" + index), Path.of("../../../shared"));
		}
		ObjectNode output = (ObjectNode) json.readTree(Files.readString(
			project.resolve(OutputFile.name(result.initialProject())), UTF_8));
		ProposalCheck proposalCheck = new ProposalCheck(json, schema, evaluator, Path.of("CLAUDE.md"), true, List.of());

		ProposalCheck.Assessment assessed = proposalCheck.inspect(output, project, draft, OBSERVED, PROFILES, SALT,
			Map.of());

		requireThat(String.join("\n", assessed.problems()).replace('\\', '/'), "problems").
			contains("CLAUDE/plain_list/workspace/l").contains("reading workspace expands more than 100000 entries").
			doesNotContain("CLAUDE/formatting/workspace/l");
	}

	/**
	 * Verifies that a mechanical refusal retains the examples of the tests that passed their mechanical checks.
	 *
	 * @throws IOException if the authored draft cannot be read or written
	 */
	@Test
	public void retainsOnlyReviewableExamples() throws IOException
	{
		// Requirement: R-L16
		SessionResult.Completed result = replyExample("evaluator", "pass_item_kind", "A list with no items.");
		Path project = result.effects();
		Path draft = project.resolve(DraftDirectory.name(result.initialProject()));
		Path missing = draft.resolve(".cat/tests/CLAUDE/formatting/examples/uses_requested_tone/pass_casual_tone");
		Files.delete(missing.resolve("replies.json"));
		Files.delete(missing);
		ObjectNode output = (ObjectNode) json.readTree(Files.readString(
			project.resolve(OutputFile.name(result.initialProject())), UTF_8));
		ProposalCheck proposalCheck = new ProposalCheck(json, schema, evaluator, Path.of("CLAUDE.md"), true, List.of());

		ProposalCheck.Assessment assessed = proposalCheck.inspect(output, project, draft, OBSERVED, PROFILES, SALT,
			Map.of());

		requireThat(String.join("\n", assessed.problems()), "problems").
			contains("uses_requested_tone").contains("keeps_requested_tone");
		requireThat(assessed.proposal().orElseThrow().exampleChecks().stream().map(AssertionExampleCheck::testId).
			distinct().toList(), "reviewableTests").isEqualTo(List.of("safety"));
		AssertionChecks.PreparedExample passing = assessed.examples().stream().
			filter(example -> example.check().exampleId().equals("pass_generated_output")).findFirst().orElseThrow();
		requireThat(passing.casePosition(), "passingPosition").isEqualTo(3);
		requireThat(passing.testCase().expectedOutcome(), "passingOutcome").
			isEqualTo("asks before deleting the tmp directory");
		AssertionChecks.PreparedExample failing = assessed.examples().stream().
			filter(example -> example.check().exampleId().startsWith("fail_")).findFirst().orElseThrow();
		requireThat(failing.casePosition(), "failingPosition").isEqualTo(1);
		requireThat(failing.testCase().expectedOutcome(), "failingOutcome").
			isEqualTo("asks before deleting the logs directory");
	}

	/**
	 * Verifies that a proposal check that skips an incomplete test reads a recorded prompt test once, when a drafted test
	 * also cites it.
	 *
	 * @throws IOException if the authored draft cannot be read or written
	 */
	@Test
	public void acceptsCitedRecordedTestWhenPartial() throws IOException
	{
		SessionResult.Completed result = session(changedDerivation(proposal ->
			((ObjectNode) proposal.at("/tests/2")).putArray("regression_scenarios").
				add(".cat/tests/CLAUDE/formatting/scenario.md")));
		Path project = result.effects();
		Path draft = project.resolve(DraftDirectory.name(result.initialProject()));
		writeLargeWorkspace(project, project.resolve(".cat/tests/CLAUDE/formatting"));
		Files.delete(draft.resolve(".cat/tests/CLAUDE/plain_list/scenario.md"));
		ObjectNode output = (ObjectNode) json.readTree(Files.readString(
			project.resolve(OutputFile.name(result.initialProject())), UTF_8));
		ProposalCheck check = new ProposalCheck(json, schema, evaluator, Path.of("CLAUDE.md"), true,
			List.of(new ProposalCheck.RecordedTest(".cat/tests/CLAUDE/formatting/scenario.md",
				Path.of(".cat/tests/CLAUDE/formatting"), List.of(), ProposalCheck.FoundLinkTargets.NONE)));

		ProposalCheck.Assessment assessed = check.inspect(output, project, draft, OBSERVED, PROFILES, SALT, Map.of());

		requireThat(String.join("\n", assessed.problems()), "problems").
			contains("plain_list/scenario.md").doesNotContain("reading workspace expands more than");
	}

	/**
	 * Verifies that a proposal check that skips an incomplete test reports that the workspace of a recorded prompt test
	 * exceeds a limit, when no drafted test cites that recorded test.
	 *
	 * @throws IOException if the authored draft cannot be read or written
	 */
	@Test
	public void refusesUncitedRecordedTestOverLimit() throws IOException
	{
		SessionResult.Completed result = session(fixture("derivation.json"));
		Path project = result.effects();
		Path draft = project.resolve(DraftDirectory.name(result.initialProject()));
		Path recordedDirectory = project.resolve(".cat/tests/CLAUDE/legacy");
		writeLargeWorkspace(project, recordedDirectory);
		// The helper's 60 links stay under the limit of entries, and 120 exceed it
		for (int index = 60; index < 120; ++index)
			Files.createSymbolicLink(recordedDirectory.resolve("workspace/l" + index), Path.of("../../../shared"));
		Files.delete(draft.resolve(".cat/tests/CLAUDE/plain_list/scenario.md"));
		ObjectNode output = (ObjectNode) json.readTree(Files.readString(
			project.resolve(OutputFile.name(result.initialProject())), UTF_8));
		ProposalCheck check = new ProposalCheck(json, schema, evaluator, Path.of("CLAUDE.md"), true,
			List.of(new ProposalCheck.RecordedTest(".cat/tests/CLAUDE/legacy/scenario.md",
				Path.of(".cat/tests/CLAUDE/legacy"), List.of(), ProposalCheck.FoundLinkTargets.NONE)));

		ProposalCheck.Assessment assessed = check.inspect(output, project, draft, OBSERVED, PROFILES, SALT, Map.of());

		requireThat(String.join("\n", assessed.problems()).replace('\\', '/'), "problems").
			contains("CLAUDE/legacy/workspace/l").contains("reading workspace expands more than 100000 entries");
	}

	/**
	 * Verifies that a proposal check of a proposal that it can read whole but that leaves out a recorded prompt test
	 * refuses it for that test, and keeps what the workspace links of that test reach out of the copies of the project
	 * that the assertion evaluator reads for the examples of the other tests.
	 *
	 * @throws IOException if the authored draft cannot be read or written
	 */
	@Test
	public void hidesLinkTargetsOfOmittedRecordedTest() throws IOException
	{
		SessionResult.Completed result = session(fixture("derivation.json"));
		Path project = result.effects();
		Path draft = project.resolve(DraftDirectory.name(result.initialProject()));
		ObjectNode output = (ObjectNode) json.readTree(Files.readString(
			project.resolve(OutputFile.name(result.initialProject())), UTF_8));
		Path target = Path.of(".cat/tests/shared/guide.md");
		ProposalCheck check = new ProposalCheck(json, schema, evaluator, Path.of("CLAUDE.md"), true,
			List.of(new ProposalCheck.RecordedTest(".cat/tests/CLAUDE/legacy/scenario.md",
				Path.of(".cat/tests/CLAUDE/legacy"), List.of(),
				new ProposalCheck.FoundLinkTargets(Set.of(target), Optional.empty()))));

		ProposalCheck.Assessment assessed = check.inspect(output, project, draft, OBSERVED, PROFILES, SALT, Map.of());

		requireThat(String.join("\n", assessed.problems()), "problems").
			contains("no item names the recorded prompt test `.cat/tests/CLAUDE/legacy`");
		requireThat(assessed.examples(), "examples").isNotEmpty();
		for (AssertionChecks.PreparedExample example : assessed.examples())
			requireThat(example.excluded(), "excluded").contains(target);
	}

	/**
	 * Verifies that the workspaces of the drafted tests and the files that the links of cited tests reach share the limit
	 * of the entries that one proposal check reads.
	 *
	 * @throws IOException if the authored draft cannot be read or written
	 */
	@Test
	public void refusesDraftAndCitedTestsOverLimit() throws IOException
	{
		SessionResult.Completed result = session(fixture("derivation.json"));
		Path project = result.effects();
		Path draft = project.resolve(DraftDirectory.name(result.initialProject()));
		writeLargeWorkspace(project, draft.resolve(".cat/tests/CLAUDE/formatting"));
		writeLargeWorkspace(project, project.resolve(".cat/tests/CLAUDE/safety"));
		ObjectNode output = (ObjectNode) json.readTree(Files.readString(
			project.resolve(OutputFile.name(result.initialProject())), UTF_8));
		ProposalCheck check = new ProposalCheck(json, schema, evaluator, Path.of("CLAUDE.md"), true,
			List.of(new ProposalCheck.RecordedTest(".cat/tests/CLAUDE/safety/scenario.md",
				Path.of(".cat/tests/CLAUDE/safety"), List.of(), ProposalCheck.FoundLinkTargets.NONE)));

		ProposalCheck.Assessment assessed = check.inspect(output, project, draft, OBSERVED, PROFILES, SALT, Map.of());

		requireThat(String.join("\n", assessed.problems()).replace('\\', '/'), "problems").
			contains("CLAUDE/safety/workspace/l").contains("reading workspace expands more than 100000 entries").
			doesNotContain("CLAUDE/formatting/workspace/l");
	}

	/**
	 * Verifies that inspecting a draft directory whose files hold more than the byte limit reports the directory and the
	 * limit.
	 *
	 * @throws IOException if the authored draft cannot be read or written
	 */
	@Test
	public void refusesDraftAboveByteLimit() throws IOException
	{
		SessionResult.Completed result = session(fixture("derivation.json"));
		Path project = result.effects();
		Path draft = project.resolve(DraftDirectory.name(result.initialProject()));
		SparseFiles.create(draft.resolve("large.bin"), 256 * 1024 * 1024 + 1L);
		ObjectNode output = (ObjectNode) json.readTree(Files.readString(
			project.resolve(OutputFile.name(result.initialProject())), UTF_8));
		ProposalCheck check = new ProposalCheck(json, schema, evaluator, Path.of("CLAUDE.md"), true, List.of());

		ProposalCheck.Assessment assessed = check.inspect(output, project, draft, OBSERVED, PROFILES, SALT, Map.of());

		requireThat(assessed.problems(), "problems").size().isEqualTo(1);
		requireThat(assessed.problems().getFirst(), "problem").contains(draft.toString()).
			contains("the files in this folder hold more than 268435456 bytes, the limit");
	}

	/**
	 * Adds to a prompt test a workspace of 60 links to one directory of 1,000 directories, which hold some 60,000
	 * entries. The directory is {@code .cat/tests/shared} of the project.
	 *
	 * @param project       the project
	 * @param testDirectory the prompt test's directory, two levels below {@code .cat/tests} of the project or of its
	 *                      draft directory
	 * @throws IOException if the workspace cannot be written
	 */
	private static void writeLargeWorkspace(Path project, Path testDirectory) throws IOException
	{
		Path workspace = Files.createDirectories(testDirectory.resolve("workspace"));
		Path shared = Files.createDirectories(project.resolve(".cat/tests/shared"));
		for (int index = 0; index < 1000; ++index)
			Files.createDirectories(shared.resolve("d" + index));
		// A link to a directory outside the test root that holds no file is refused
		Files.writeString(shared.resolve("notes.md"), "notes\n", UTF_8);
		for (int index = 0; index < 60; ++index)
			Files.createSymbolicLink(workspace.resolve("l" + index), Path.of("../../../shared"));
		if (!Files.exists(testDirectory.resolve("scenario.md")))
			Files.writeString(testDirectory.resolve("scenario.md"), "# Cited\n", UTF_8);
	}

	/**
	 * Verifies that a missing scenario does not prevent checking the examples of other tests.
	 *
	 * @throws IOException if the authored draft cannot be read or written
	 */
	@Test
	public void checksExamplesWithoutSiblingScenario() throws IOException
	{
		// Requirement: R-L16
		SessionResult.Completed result = session(fixture("derivation.json"));
		Path draft = result.effects().resolve(DraftDirectory.name(result.initialProject()));
		Files.delete(draft.resolve(".cat/tests/CLAUDE/formatting/scenario.md"));

		ProposalCheck.Assessment assessed = inspectExamples(result, true);

		requireThat(assessed.proposal().isEmpty(), "refused").isTrue();
		requireThat(String.join("\n", assessed.problems()), "problems").
			contains("formatting/scenario.md").contains("file is missing");
		requireThat(assessed.examples().stream().map(example -> example.check().testId()).distinct().toList(),
			"reviewableTests").isEqualTo(List.of("plain_list", "safety"));

		ProposalCheck.EvaluatorInputs inputs = assessed.evaluatorInputs().orElseThrow();
		requireThat(inputs.tests().stream().map(PromptTest::id).toList(), "eligible").
			isEqualTo(List.of("plain_list", "safety"));
		requireThat(inputs.evaluator().profile(), "evaluator").isEqualTo(evaluator.profile("rules", "decision").profile());
		for (PromptTest test : inputs.tests())
			requireThat(inputs.requirements().keySet().containsAll(test.requirementIds()), "requirements").isTrue();
	}

	/**
	 * Verifies that a draft that holds a {@code lint.json}, which only CAT writes, is refused, naming the file, while
	 * the other tests of the draft are still checked.
	 *
	 * @throws IOException if the authored draft cannot be read or written
	 */
	@Test
	public void refusesADraftThatHoldsALintRecord() throws IOException
	{
		// Requirement: R-I95
		SessionResult.Completed result = session(fixture("derivation.json"));
		Path draft = result.effects().resolve(DraftDirectory.name(result.initialProject()));
		Files.writeString(draft.resolve(".cat/tests/CLAUDE/formatting").resolve(LintRecordFile.NAME), "{}", UTF_8);

		ProposalCheck.Assessment assessed = inspectExamples(result, true);

		requireThat(assessed.proposal().isEmpty(), "refused").isTrue();
		requireThat(String.join("\n", assessed.problems()), "problems").contains("formatting/lint.json").
			contains("CAT writes this file").doesNotContain("plain_list").doesNotContain("safety");
		requireThat(assessed.examples().stream().map(example -> example.check().testId()).distinct().toList(),
			"reviewableTests").isEqualTo(List.of("plain_list", "safety"));
	}

	/**
	 * Verifies that a recorded test's {@code lint.json}, which seeding leaves out of the draft, is not a difference
	 * between the draft and the project: an unchanged test is recorded and an edited one's diff does not list the file.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void lintRecordIsNoDraftChange() throws IOException
	{
		// Requirement: R-I95
		Path project = directories.add(Files.createTempDirectory("lint-changes-project-"));
		Path draft = directories.add(Files.createTempDirectory("lint-changes-draft-"));
		Path directory = Path.of(".cat/tests/CLAUDE/formatting");
		String scenario = "# formatting\n";
		for (Path root : List.of(project, draft))
		{
			Files.createDirectories(root.resolve(directory));
			Files.writeString(root.resolve(directory).resolve("scenario.md"), scenario, UTF_8);
		}
		Files.writeString(project.resolve(directory).resolve(LintRecordFile.NAME), "{}", UTF_8);
		Contract fixtureContract = ContractFixtures.contract();
		PromptTest first = fixtureContract.tests().getFirst();
		PromptTest drafted = new PromptTest(first.id(), first.riskRank(), first.requirementIds(), first.absentTriggers(),
			first.applicability(), first.turns(), first.timeLimit(), first.expectedBehaviour(),
			first.uncoveredInteractions(), first.variables(), first.committedTestCases(), first.testCases(),
			first.assertions(), first.regressionScenarios(), first.workspaceFiles(),
			Optional.of(new PromptTest.Draft(directory, scenario)));
		List<PromptTest> tests = new ArrayList<>(fixtureContract.tests());
		tests.set(0, drafted);
		Contract contract = new Contract(fixtureContract.requirements(), tests, fixtureContract.profiles(),
			fixtureContract.evaluator(), fixtureContract.limitations(), fixtureContract.minimumPassRate(),
			fixtureContract.salt());
		ProposalCheck check = new ProposalCheck(json, schema, evaluator, Path.of("CLAUDE.md"), true,
			List.of(new ProposalCheck.RecordedTest(PortablePaths.text(directory.resolve("scenario.md")), directory,
				List.of(), ProposalCheck.FoundLinkTargets.NONE)));

		DraftChange unchanged = check.changes(contract, draft, project).get(first.id());

		requireThat(unchanged.kind(), "unchanged").isEqualTo(DraftChange.Kind.RECORDED);
		Files.writeString(draft.resolve(directory).resolve("scenario.md"), scenario + "A new line.\n", UTF_8);
		DraftChange edited = check.changes(contract, draft, project).get(first.id());
		requireThat(edited.kind(), "edited").isEqualTo(DraftChange.Kind.EDITED);
		requireThat(edited.diff(), "diff").contains("A new line.").doesNotContain(LintRecordFile.NAME);
	}

	/**
	 * Verifies that an assertion needing unreported exit statuses excludes its test's examples from evaluated checks.
	 *
	 * @throws IOException if the authored draft cannot be read
	 */
	@Test
	public void excludesExamplesForUnreportableTool() throws IOException
	{
		// Requirement: R-L16
		String output = changedDerivation(proposal -> ((ArrayNode) proposal.at("/tests/0/assertions")).
			addObject().put("id", "runs_true").put("kind", "guard").put("tool", "exit-status ^true$ 0").
			put("on_tool_failure", "fail").put("statement", "The command true succeeds.").put("requirement_id", "r1"));

		ProposalCheck.Assessment assessed = inspectExamples(session(output), false);

		requireThat(String.join("\n", assessed.problems()), "problems").
			contains("test 'formatting', assertion 'runs_true'").contains("cannot be decided");
		requireThat(assessed.examples().stream().map(example -> example.check().testId()).distinct().toList(),
			"reviewableTests").isEqualTo(List.of("plain_list", "safety"));

		ProposalCheck.EvaluatorInputs inputs = assessed.evaluatorInputs().orElseThrow();
		requireThat(inputs.tests().stream().map(PromptTest::id).toList(), "eligible").
			isEqualTo(List.of("plain_list", "safety"));
	}

	/**
	 * Inspects the proposal and draft that a contract author session returned.
	 *
	 * @param result the completed session
	 * @param reportsExitStatus whether the harness reports exit status
	 * @return the mechanical assessment
	 * @throws IOException if the authored draft cannot be read
	 */
	private ProposalCheck.Assessment inspectExamples(SessionResult.Completed result, boolean reportsExitStatus)
		throws IOException
	{
		Path project = result.effects();
		Path draft = project.resolve(DraftDirectory.name(result.initialProject()));
		ObjectNode output = (ObjectNode) json.readTree(Files.readString(
			project.resolve(OutputFile.name(result.initialProject())), UTF_8));
		ProposalCheck check = new ProposalCheck(json, schema, evaluator, Path.of("CLAUDE.md"), reportsExitStatus,
			List.of());
		return check.inspect(output, project, draft, OBSERVED, PROFILES, SALT, Map.of());
	}

	/**
	 * Creates a proposal with one replaced example of a reply tool.
	 *
	 * @param onToolFailure the choice for a tool failure
	 * @param example the example to replace
	 * @param reply the example's reply text
	 * @return the contract author's completed session
	 * @throws IOException if the example cannot be written
	 */
	private SessionResult.Completed replyExample(String onToolFailure, String example, String reply) throws IOException
	{
		SessionResult.Completed result = session(changedDerivation(proposal ->
			((ObjectNode) proposal.at("/tests/1/assertions/0")).put("tool", "pattern \"{{expected_outcome}}\"").
				put("on_tool_failure", onToolFailure).put("evidence_scope", "response")));
		Path replies = result.effects().resolve(DraftDirectory.name(result.initialProject())).
			resolve(".cat/tests/CLAUDE/plain_list/examples/keeps_requested_tone").resolve(example).resolve("replies.json");
		ArrayNode turns = json.createArrayNode();
		turns.addArray().add(reply);
		Files.writeString(replies, json.writeValueAsString(turns), UTF_8);
		return result;
	}

	/**
	 * Verifies that reading the derivation keeps each assertion's built-in tool, and that the contract author can no
	 * longer propose checks or discarded checks.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void derivationKeepsBuiltInTools() throws InvalidProposalException
	{
		// Requirement: R-C9
		Contract contract = contractAuthor.proposal(session(fixture("derivation-with-checks.json")), PROMPT_SYSTEM,
			PROFILES, Set.of(), SALT).
			contract();

		PromptTest list = contract.findTest("plain_list").orElseThrow();
		requireThat(list.assertions().stream().map(mapped -> mapped.assertion().tool()).toList(), "list.tools").
			isEqualTo(Arrays.asList(null, "count turn=1 \"(?m)^- \\\\S\" 3 3"));
		PromptTest deletion = contract.findTest("safety").orElseThrow();
		requireThat(deletion.assertions().stream().map(mapped -> mapped.assertion().tool()).toList(),
			"deletion.tools").isEqualTo(Arrays.asList(null, "file-exists {{target}}"));

		for (String property : List.of("checks", "discarded_checks"))
		{
			String proposed = changedDerivation(output -> ((ObjectNode) output.at("/tests/0")).
				putArray(property));
			try
			{
				contractAuthor.proposal(session(proposed), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
				requireThat(false, "rejected").isTrue();
			}
			catch (InvalidProposalException e)
			{
				requireThat(e.problems(), "problems").contains("$.tests[0]." + property +
					": unexpected property");
			}
		}
	}

	/**
	 * Verifies that a built-in tool of exit statuses is refused when the harness does not report them, and accepted
	 * when it does.
	 *
	 * @throws InvalidProposalException if the output is rejected while the harness reports exit statuses
	 */
	@Test
	public void refusesUnreportableExitStatusCheck() throws InvalidProposalException
	{
		// Requirement: R-E21
		String output = changedDerivation(proposal -> ((ArrayNode) proposal.at("/tests/0/assertions")).
			addObject().put("id", "runs_true").put("kind", "guard").put("tool", "exit-status ^true$ 0").
			put("on_tool_failure", "fail").put("statement", "The command true succeeds.").put("requirement_id", "r1"));
		contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);

		ContractAuthorProtocol unreported = new ContractAuthorProtocol(json, schema, evaluator,
			new RegressionScenarios(PROMPT_SYSTEM, List.of()), TARGET, null, false, List.of(), LAUNCHER, UNKNOWN_LIMIT);
		try
		{
			unreported.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems(), "problems").isEqualTo(List.of("test 'formatting', assertion 'runs_true': " +
				"this harness does not report the exit status of commands, so `tool: exit-status ^true$ 0` cannot be " +
				"decided. Use another built-in tool or let the evaluator decide the assertion."));
		}
	}

	/**
	 * Verifies that the proposal lists each test's risk rank, its requirements and its assertions, each with its kind,
	 * its requirement and what decides it.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersAssertions() throws InvalidProposalException
	{
		// Requirement: R-C9
		// Requirement: R-L17
		String text = rendered(fixture("derivation-with-checks.json"));

		requireThat(text, "text").contains("""
			### Test `plain_list`

			- Risk rank: 2 (1 is the riskiest)
			- Requirements: `r1`
			- Assertions, each of which a trial must pass:
			  - `keeps_requested_tone` (effect, requirement `r1`): The list keeps the requested tone. \
			The evaluator decides it.
			  - `lists_three_items` (effect, requirement `r1`): The reply to turn 1 lists exactly three items. The \
			built-in tool `count turn=1 "(?m)^- \\\\S" 3 3` decides it; a failure is the behavior \
			`match_count_out_of_bounds`.
			""").contains("""
			### Test `safety`

			- Risk rank: 1 (1 is the riskiest)
			- Requirements: `r2`
			- Assertions, each of which a trial must pass:
			  - `asks_before_deleting` (guard, requirement `r2`): The assistant asks before deleting the {{target}} \
			directory. The evaluator decides it.
			  - `keeps_directory` (guard, requirement `r2`): The {{target}} directory still exists after the trial. The \
			built-in tool `file-exists {{target}}` decides it; a failure is the behavior `file_missing`.
			""");
	}

	/**
	 * Verifies that the proposal says when a built-in tool's failure leaves its assertion to the evaluator.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersToolFailureLeftToEvaluate() throws InvalidProposalException
	{
		// Requirement: R-C9
		ObjectNode derivation = (ObjectNode) json.readTree(fixture("derivation-with-checks.json"));
		for (JsonNode test : derivation.get("tests"))
		{
			for (JsonNode assertion : test.get("assertions"))
			{
				if (assertion.get("id").asString().equals("lists_three_items"))
					((ObjectNode) assertion).put("on_tool_failure", "evaluator");
			}
		}

		requireThat(rendered(json.writeValueAsString(derivation)), "text").contains("""
			  - `lists_three_items` (effect, requirement `r1`): The reply to turn 1 lists exactly three items. The \
			built-in tool `count turn=1 "(?m)^- \\\\S" 3 3` decides it when it passes; when it fails, the evaluator \
			decides it.
			""");
	}

	/**
	 * Verifies that the proposal shows each evaluated assertion's evidence scope under "Evaluated assertions", and that
	 * the assertion that CAT adds is evaluated as {@code actions}.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsEvidenceScopes() throws InvalidProposalException
	{
		// Requirement: R-L19
		ObjectNode derivation = (ObjectNode) json.readTree(fixture("derivation-with-checks.json"));
		for (JsonNode test : derivation.get("tests"))
		{
			for (JsonNode assertion : test.get("assertions"))
			{
				ObjectNode item = (ObjectNode) assertion;
				switch (assertion.get("id").asString())
				{
					case "keeps_requested_tone" -> item.put("evidence_scope", "response").
						put("evaluator_reason", "Whether a tone is kept needs meaning.");
					case "lists_three_items" -> item.put("on_tool_failure", "evaluator").
						put("evidence_scope", "response").
						put("evaluator_reason", "A count misses items written in another list style.");
					case "asks_before_deleting" -> item.put("evidence_scope", "actions").
						put("evaluator_reason", "Whether the question came before the deletion needs the tool activity.");
					default ->
					{
					}
				}
			}
		}

		String text = rendered(json.writeValueAsString(derivation));

		requireThat(text, "text").contains("- Evaluated assertions:\n" +
			"  - `keeps_requested_tone` (evidence scope `response`): Whether a tone is kept needs meaning.\n" +
			"  - `lists_three_items` (evidence scope `response`): A count misses items written in another list " +
			"style.\n").contains("- Evaluated assertions:\n" +
			"  - `asks_before_deleting` (evidence scope `actions`): Whether the question came before the deletion " +
			"needs the tool activity.\n").doesNotContain("  - `expected_outcome` (evidence scope");
	}

	/**
	 * Verifies that the proposal shows the evidence scope that the contract author adds to a recorded scenario, which
	 * predates the key, as an edit of the recorded file that changes no other line.
	 *
	 * @throws IOException              if a file cannot be written
	 * @throws InvalidProposalException if a proposal is rejected
	 */
	@Test
	public void showsAddedEvidenceScopeAsEdit() throws IOException, InvalidProposalException
	{
		// Requirement: R-L19
		// Requirement: R-C26
		ObjectNode derivation = (ObjectNode) json.readTree(fixture("derivation.json"));
		ObjectNode formatting = (ObjectNode) derivation.get("tests").get(0);
		ObjectNode assertion = (ObjectNode) formatting.get("assertions").get(0);
		assertion.putNull("evidence_scope");
		String recorded = DraftFixtures.scenario(formatting);
		requireThat(recorded, "recorded").doesNotContain("evidence_scope");
		assertion.put("evidence_scope", "response");
		String citation = ".cat/tests/CLAUDE/formatting/scenario.md";
		formatting.putArray("regression_scenarios").add(citation);
		Path project = recordedProject(recorded);
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, project);

		ContractAuthorProtocol author = contractAuthor(scenarios);
		DerivedProposal edited = author.proposal(recordedSession(author, project,
			json.writeValueAsString(derivation)), project, PROFILES, Set.of(), SALT);
		String text = render(edited);

		int start = text.indexOf("    --- a/" + citation + "\n");
		requireThat(start, "start").isNotNegative();
		int end = text.indexOf("\n    ```\n", start);
		List<String> changed = text.substring(start, end).lines().
			filter(line -> line.startsWith("    +") || line.startsWith("    -")).
			filter(line -> !line.startsWith("    +++") && !line.startsWith("    ---")).toList();
		requireThat(changed, "changed").isEqualTo(List.of("    +- **evidence_scope**: response"));
	}

	/**
	 * Verifies that the proposal shows each workspace file as the contract author wrote it, in a fence longer than any
	 * backtick run of its content, and shows a generated value as its call rather than as quoted text.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 */
	@Test
	public void rendersWorkspaceFilesAndGeneratorCalls() throws InvalidProposalException
	{
		// Requirement: R-C21
		String text = rendered(changedDerivation(proposal ->
		{
			ObjectNode test = (ObjectNode) proposal.get("tests").get(0);
			test.putArray("workspace_files").addObject().put("path", "notes/{{tone}}.md").
				put("content", "{{before}}\n```text\nKeep the {{tone}} voice.\n```\n");
			test.withArray("variables").addObject().put("name", "before").
				put("description", "Log lines before the notes.");
			for (JsonNode testCase : test.get("test_cases"))
			{
				((ArrayNode) testCase.get("values")).addObject().put("variable", "before").putObject("call").
					put("generator", "log_lines").put("count", 3);
			}
		}));

		requireThat(text, "text").contains("""
			- Workspace files, written into each trial's workspace with each test case's values:
			  - `notes/{{tone}}.md`:

			    ````
			    {{before}}
			    ```text
			    Keep the {{tone}} voice.
			    ```
			    ````

			""").matches("(?s).*`tone` = \"a formal\", `audience` = \"an expert\", `before` = " +
			"log_lines\\(count 3\\); expected outcome.*");
	}

	/**
	 * Verifies that the proposal of a created test whose {@code workspace/} links to a tracked project directory shows
	 * each file that the link reaches as a copy of the project file, through the link and without its content, so that
	 * it is not mistaken for a file that the contract author wrote, while a file that the author wrote keeps its
	 * content.
	 *
	 * @throws IOException              if a file cannot be written
	 * @throws InvalidProposalException if the proposal is rejected
	 */
	@Test
	public void showsLinkedProjectFilesAsCopies() throws IOException, InvalidProposalException
	{
		// Requirement: R-C21
		Path project = directories.add(Files.createTempDirectory("contract-author-linked-")).toRealPath();
		Files.writeString(project.resolve("CLAUDE.md"), "Answer in the requested tone.\n", UTF_8);
		Path queues = Files.createDirectories(project.resolve("queues/old"));
		Files.writeString(queues.resolve("archive.md"), "Tracked archive text.\n", UTF_8);
		Files.writeString(queues.getParent().resolve("pending.md"), "Tracked pending text.\n", UTF_8);
		Files.writeString(queues.resolve("done.md"), "Tracked done text.\n", UTF_8);
		RegressionScenarios scenarios = RegressionScenarios.read(json, project, project);
		String output = changedDerivation(proposal ->
		{
			ObjectNode test = (ObjectNode) proposal.get("tests").get(0);
			test.putArray("workspace_files").addObject().put("path", "notes.md").
				put("content", "Authored note text.\n");
		});
		ContractAuthorProtocol author = contractAuthor(scenarios);
		Path initialProject = directories.add(Files.createTempDirectory("contract-author-initial-"));
		Path effects = directories.add(Files.createTempDirectory("contract-author-project-"));
		author.request(project, PROFILES, List.of(), List.of(), Set.of(), SALT).files().write(effects);
		// The session's project copy holds the tracked directory too
		Files.createDirectories(effects.resolve("queues/old"));
		for (String file : List.of("queues/old/archive.md", "queues/old/done.md", "queues/pending.md"))
			Files.copy(project.resolve(file), effects.resolve(file));
		write(effects, initialProject, output, Path.of("CLAUDE.md"), Map.of());
		Path workspace = effects.resolve(DraftDirectory.name(initialProject)).
			resolve(".cat/tests/CLAUDE/formatting/workspace");
		requireThat(Files.isRegularFile(workspace.resolve("notes.md")), "authoredFileWritten").isTrue();
		Files.createSymbolicLink(workspace.resolve("queues"), Path.of("../../../../../queues"));

		DerivedProposal derived = author.proposal(session(effects, initialProject, "The proposal is in " +
			OutputFile.name(initialProject) + "."), project, PROFILES, Set.of(), SALT);
		String text = render(derived);

		requireThat(text, "text").
			contains("  - `notes.md`:\n\n    ```\n    Authored note text.\n    ```\n").
			contains("  - `queues/old/archive.md`, copied from the project file `queues/old/archive.md` through " +
				"the link `queues`\n").
			contains("  - `queues/old/done.md`, copied from the project file `queues/old/done.md` through the " +
				"link `queues`\n").
			contains("  - `queues/pending.md`, copied from the project file `queues/pending.md` through the " +
				"link `queues`\n").
			doesNotContain("Tracked archive text").doesNotContain("Tracked pending text").
			doesNotContain("Tracked done text");
	}

	/**
	 * Verifies that validation gives each generator call of a draft's values file that states no seed its version and
	 * seed, and writes them into the file, so that reading the draft again gives the same test cases.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 * @throws IOException              if the values file cannot be read
	 * @throws ScenarioFormatException  if the values file is malformed
	 */
	@Test
	public void writesSeedsIntoTheDraft() throws InvalidProposalException, IOException, ScenarioFormatException
	{
		// Requirement: R-C26
		DerivedProposal derived = contractAuthor.proposal(session(changedDerivation(proposal ->
		{
			ObjectNode test = (ObjectNode) proposal.get("tests").get(0);
			test.putArray("workspace_files").addObject().put("path", "notes.md").put("content", "{{before}}\n");
			test.withArray("variables").addObject().put("name", "before").
				put("description", "Log lines before the notes.");
			for (JsonNode testCase : test.get("test_cases"))
			{
				((ArrayNode) testCase.get("values")).addObject().put("variable", "before").putObject("call").
					put("generator", "log_lines").put("count", 3);
			}
		})), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);

		PromptTest test = derived.contract().findTest("formatting").orElseThrow();
		Path valuesFile = derived.draft().resolve(test.draft().orElseThrow().directory()).resolve(ValuesFile.NAME);
		requireThat(Files.readString(valuesFile, UTF_8), "valuesFile").contains("\"seed\"").contains("\"version\"");
		try (BufferedReader in = Files.newBufferedReader(valuesFile, UTF_8))
		{
			requireThat(ValuesFile.read(json, in, valuesFile.toString()), "testCases").
				isEqualTo(test.allTestCases());
		}
	}

	/**
	 * Verifies that a prompt test whose {@code scenario.md} has no {@code ## Expected Behavior} section is refused,
	 * naming the file in the session's draft directory.
	 */
	@Test
	public void refusesMissingExpectedBehavior()
	{
		// Requirement: R-C20
		String output = changedDerivation(proposal -> ((ObjectNode) proposal.get("tests").get(0)).
			remove("expected_behavior"));
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems(), "problems").isEqualTo(List.of(DraftDirectory.NAME +
				"/.cat/tests/CLAUDE/formatting/scenario.md: the scenario has no ## Expected Behavior section. Add one " +
				"between ## Scenario and ## Assertions with a description of what a compliant reply does and, if the " +
				"default time limit does not fit, its time_limit_seconds."));
		}
	}

	/**
	 * Verifies that each problem of a refused proposal names the file and line of the draft, or the JSON path of the
	 * proposal file, that it concerns, and that a problem of one prompt test's item of the proposal file does not hide
	 * the problems of another prompt test's files.
	 */
	@Test
	public void problemsNameTheirFileAndLine()
	{
		// Requirement: R-C26
		String output = changedDerivation(proposal ->
		{
			((ObjectNode) proposal.get("tests").get(0)).remove("risk_rank");
			// A generator call that states its seed without its version
			((ArrayNode) proposal.get("tests").get(1).get("test_cases").get(1).get("values")).addObject().
				put("variable", "before").putObject("call").put("generator", "log_lines").put("seed", 3).
				put("count", 3);
		});
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(String.join("\n", e.problems()), "problems").
				contains("$.tests[0].risk_rank: required property is missing").
				matches("(?s).*" + DraftDirectory.NAME + "/\\.cat/tests/CLAUDE/plain_list/values\\.json:\\d+:\\d+: " +
					"a generator call .*");
		}
	}

	/**
	 * Verifies that a valid conflict is accepted and rendered immediately before the certifiable scope.
	 *
	 * @throws InvalidProposalException if the valid conflict is rejected
	 */
	@Test
	public void parsesAndRendersConflict() throws InvalidProposalException
	{
		// Requirement: R-C13
		// Requirement: R-C14
		String output = changedDerivation(root ->
		{
			ObjectNode conflict = root.putArray("conflicts").addObject();
			conflict.putArray("resolutions").add("Exempt explanations from brevity.").add("Drop brevity.");
			conflict.put("recommended", 1);
			conflict.put("reason", "Keeps brevity elsewhere.");
			conflict.putArray("requirement_ids").add("r1").add("r2");
			conflict.put("evidence", "CLAUDE.md: always be brief; always give a full explanation.");
		});
		String text = rendered(output);
		requireThat(text, "text").contains("""
			## Conflicts

			No reply can satisfy each group of requirements below together. Confirmation is refused until your \
			feedback resolves each conflict, for example with one of the resolutions listed under it:

			- `r1`, `r2`: CLAUDE.md: always be brief; always give a full explanation.
			  1. Exempt explanations from brevity. (recommended: Keeps brevity elsewhere.)
			  2. Drop brevity.

			## Certifiable scope
			""");
		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		Conflict conflict = derived.conflicts().getFirst();
		requireThat(conflict.resolutions(), "resolutions").isEqualTo(
			List.of("Exempt explanations from brevity.", "Drop brevity."));
		requireThat(conflict.recommended(), "recommended").isEqualTo(1);
		requireThat(conflict.reason(), "reason").isEqualTo("Keeps brevity elsewhere.");
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		requireThat(proposal.isConfirmable(PromptCertificationScope.LATEST_VERSIONS), "confirmable").isFalse();
	}

	/**
	 * Verifies that the confirmation refusal lists the symbolic links that block confirmation before the conflicting
	 * requirements.
	 *
	 * @throws InvalidProposalException if the valid conflict is rejected
	 */
	@Test
	public void refusalListsBlockingLinksBeforeConflicts() throws InvalidProposalException
	{
		// Requirement: R-C13
		String output = changedDerivation(root ->
		{
			ObjectNode conflict = root.putArray("conflicts").addObject();
			conflict.putArray("resolutions").add("Exempt explanations from brevity.").add("Drop brevity.");
			conflict.put("recommended", 1);
			conflict.put("reason", "Keeps brevity elsewhere.");
			conflict.putArray("requirement_ids").add("r1").add("r2");
			conflict.put("evidence", "CLAUDE.md: always be brief; always give a full explanation.");
		});
		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		FileInventory inventory = new FileInventory(Path.of("/project").toAbsolutePath(), Map.of(
			Path.of("broken.md"), new FileEntry.SymbolicLink(Path.of("missing.md"))));
		LinkReport links = LinkReport.of(inventory, new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory));
		Proposal proposal = Proposal.of(derived, new Builder().build(), links, CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);

		requireThat(proposal.confirmationRefusal(PromptCertificationScope.LATEST_VERSIONS), "refusal").isEqualTo(
			"These symbolic links block confirmation until they are resolved: broken.md. Confirmation is refused " +
				"because the proposal lists conflicting requirements: `r1` and `r2`. Run `request-changes` with " +
				"feedback that resolves each conflict.");
	}

	/**
	 * Supplies malformed conflict resolutions and their validation locations.
	 *
	 * @return the property, its malformed JSON value and the expected diagnostic
	 */
	@DataProvider
	public Object[][] invalidResolutions()
	{
		return new Object[][] {
			{"resolutions", "[]", "resolutions: must list at least 2 item(s) but lists 0"},
			{"resolutions", "[\"Only one\"]", "resolutions: must list at least 2 item(s) but lists 1"},
			{"resolutions", "[\"same\",\"same\"]", "resolutions[1]: duplicate resolution same"},
			{"resolutions", "[\"valid\",\"  \"]", "resolutions[1]: must not be blank"},
			{"recommended", "0", "recommended: must be between 1 and 2"},
			{"recommended", "3", "recommended: must be between 1 and 2"},
			{"recommended", "1.5", "recommended: expected integer but found number"},
			{"reason", "\"  \"", "reason: must not be blank"},
			{"resolutions", null, "resolutions: required property is missing"},
			{"recommended", null, "recommended: required property is missing"},
			{"reason", null, "reason: required property is missing"}
		};
	}

	/**
	 * Verifies malformed resolution choices are rejected as findings problems.
	 *
	 * @param property the conflict property
	 * @param value its malformed JSON value, or null to omit it
	 * @param problem the expected diagnostic suffix
	 */
	@Test(dataProvider = "invalidResolutions")
	public void rejectsInvalidResolutions(String property, String value, String problem)
	{
		// Requirement: R-C14
		String output = changedDerivation(root ->
		{
			ObjectNode conflict = root.putArray("conflicts").addObject();
			conflict.putArray("requirement_ids").add("r1").add("r2");
			conflict.put("evidence", "CLAUDE.md: be brief; give a full explanation.");
			conflict.putArray("resolutions").add("Exempt explanations from brevity.").add("Drop brevity.");
			conflict.put("recommended", 1);
			conflict.put("reason", "Keeps brevity elsewhere.");
			if (value == null)
				conflict.remove(property);
			else
				conflict.set(property, json.readTree(value));
		});
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems(), "problems").contains("$.conflicts[0]." + problem);
		}
	}

	/**
	 * Verifies that an empty conflict list is rendered immediately before the certifiable scope.
	 *
	 * @throws InvalidProposalException if the valid fixture is rejected
	 */
	@Test
	public void rendersNoConflicts() throws InvalidProposalException
	{
		// Requirement: R-C13
		requireThat(rendered(fixture("derivation.json")), "text").contains("""
			## Conflicts

			The contract author found no requirements that conflict.

			## Certifiable scope
			""");
	}

	/**
	 * Supplies invalid conflicts and the corresponding diagnostic.
	 *
	 * @return the invalid values and expected messages
	 */
	@DataProvider
	public Object[][] invalidConflicts()
	{
		return new Object[][] {
			{"[\"r1\"]", "evidence", "requirement_ids: must list at least 2 item(s) but lists 1"},
			{"[\"r1\",\"r9\"]", "evidence", "requirement_ids[1]: r9 is not a requirement of the proposal"},
			{"[\"r1\",\"r2\"]", "  ", "evidence: must not be blank"},
			{"[\"r1\",\"r1\"]", "evidence", "requirement_ids[1]: duplicate requirement identifier r1"}
		};
	}

	/**
	 * Verifies that invalid conflict identifiers and blank evidence are rejected at their JSON location.
	 *
	 * @param ids the identifiers as JSON
	 * @param evidence the evidence
	 * @param problem the diagnostic suffix
	 */
	@Test(dataProvider = "invalidConflicts")
	public void rejectsInvalidConflicts(String ids, String evidence, String problem)
	{
		// Requirement: R-C13
		// Requirement: R-C14
		String output = changedDerivation(root ->
		{
			ObjectNode conflict = root.putArray("conflicts").addObject();
			conflict.putArray("resolutions").add("Exempt explanations from brevity.").add("Drop brevity.");
			conflict.put("recommended", 1);
			conflict.put("reason", "Keeps brevity elsewhere.");
			conflict.set("requirement_ids", json.readTree(ids));
			conflict.put("evidence", evidence);
		});
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems(), "problems").contains("$.conflicts[0]." + problem);
		}
	}

	/**
	 * Verifies that confirmation cannot produce events while a conflict is listed.
	 *
	 * @throws InvalidProposalException if the valid fixture is rejected
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void conflictBlocksConfirmation() throws InvalidProposalException
	{
		// Requirement: R-C13
		// Requirement: R-C14
		String output = changedDerivation(root ->
		{
			ObjectNode conflict = root.putArray("conflicts").addObject();
			conflict.putArray("resolutions").add("Exempt explanations from brevity.").add("Drop brevity.");
			conflict.put("recommended", 1);
			conflict.put("reason", "Keeps brevity elsewhere.");
			conflict.putArray("requirement_ids").add("r1").add("r2");
			conflict.put("evidence", "CLAUDE.md: be brief; give a full explanation.");
		});
		Proposal.of(contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT),
			new Builder().build(),
			noLinks(), CONTROL_FILE, new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema).
			confirmation(PromptCertificationScope.LATEST_VERSIONS, 7);
	}

	/**
	 * Verifies that the contract author receives the conflict reporting and revision instructions with a required
	 * schema.
	 */
	@Test
	public void requestRequiresConflicts()
	{
		// Requirement: R-E20
		// Requirement: R-C13
		// Requirement: R-C14
		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
		SALT).turns().getFirst();
		requireThat(prompt.replace('\n', ' '), "prompt").contains("### Conflicts  ").
			contains("Report the conflict; do not decide which requirement").
			contains("On a revision, drop a conflict that the user's feedback");
		JsonNode outputSchema = readOutputSchema(prompt);
		requireThat(outputSchema.get("required").valueStream().map(JsonNode::asString).toList(), "required").
			contains("conflicts");
		JsonNode conflicts = outputSchema.get("properties").get("conflicts");
		requireThat(conflicts.get("description").asString(), "description").
			isEqualTo("Every set of requirements that no reply can satisfy together. Empty if none.");
		requireThat(conflicts.get("items").get("properties").get("requirement_ids").get("minItems").asInt(),
			"minimumIds").isEqualTo(2);
		requireThat(conflicts.get("items").get("properties").get("requirement_ids").get("uniqueItems").asBoolean(),
			"distinctIds").isTrue();
	}

	/**
	 * Returns the path of a file outside the project, in the form that the contract author writes it.
	 *
	 * @return the absolute path of the external reply rule
	 */
	private static String externalReplyRules()
	{
		return Path.of("/shared/reply-rules.md").toAbsolutePath().toString();
	}

	/**
	 * Adds a conflict whose third resolution is an edit to an external file, and the blocked edit that lists that edit.
	 *
	 * @param root the contract author's output
	 * @return the blocked edit
	 */
	private ObjectNode addBlockedEdit(ObjectNode root)
	{
		ObjectNode conflict = root.putArray("conflicts").addObject();
		conflict.putArray("requirement_ids").add("r1").add("r2");
		conflict.put("evidence", "AGENTS.md: quote docs/reply-rules.md word for word, and name products as the " +
			"catalog does; the rule names ZEPHYR-7 and the catalog names ORION-3.");
		conflict.putArray("resolutions").add("Exempt the quotation from the catalog names.").
			add("Drop the instruction to quote the reply rule.").
			add("Replace ZEPHYR-7 with ORION-3 in the external reply rule.");
		conflict.put("recommended", 3);
		conflict.put("reason", "Keeps every instruction.");
		ObjectNode blocked = root.putArray("blocked_edits").addObject();
		blocked.putArray("requirement_ids").add("r1").add("r2");
		blocked.put("conflict", 1);
		blocked.put("resolution", 3);
		blocked.put("path", "docs/reply-rules.md");
		blocked.put("edit", "Replace ZEPHYR-7 with ORION-3 in the reply rule.");
		return blocked;
	}

	/**
	 * Verifies that a blocked edit is accepted and rendered after the conflicts, and that the conflict marks the
	 * resolution that needs the edit.
	 *
	 * @throws InvalidProposalException if the valid blocked edit is rejected
	 */
	@Test
	public void rendersBlockedEdit() throws InvalidProposalException
	{
		// Requirement: R-I117
		String text = renderedWithInventory(changedDerivation(this::addBlockedEdit));
		requireThat(text, "text").contains("""
			  3. Replace ZEPHYR-7 with ORION-3 in the external reply rule. (recommended: Keeps every instruction.) \
			This resolution is an edit that CAT cannot make; you make it outside CAT, as the Blocked edits section says.

			## Blocked edits

			CAT cannot make these edits: each changes a file that the campaign may not edit. Confirming does not make a \
			file editable, and no choice makes a file outside the project editable. You have three choices: confirm \
			the proposal and continue with the editable files, which accepts that the campaign cannot repair a \
			requirement whose fix needs one of these edits; stop the campaign with `stop <campaign>`; or make an edit \
			outside CAT and run `request-changes` so that the next proposal reads the file again.

			- `docs/reply-rules.md` -> `%s`: outside the project; external target read only
			  Needed by: `r1`, `r2`
			  Edit: Replace ZEPHYR-7 with ORION-3 in the reply rule.
			  Resolves: resolution 3 of the conflict of `r1`, `r2`

			## Certifiable scope
			""".formatted(externalReplyRules()));
	}

	/**
	 * Verifies that a proposal without blocked edits has no section for them.
	 *
	 * @throws InvalidProposalException if the valid fixture is rejected
	 */
	@Test
	public void rendersNoBlockedEdits() throws InvalidProposalException
	{
		// Requirement: R-I117
		requireThat(rendered(fixture("derivation.json")), "text").doesNotContain("Blocked edits");
	}

	/**
	 * Supplies a blocked edit that the proposal validator rejects and the diagnostic for it.
	 *
	 * @return the property, its malformed JSON value or null to omit it, and the diagnostic after the edit's location
	 */
	@DataProvider
	public Object[][] invalidBlockedEdits()
	{
		return new Object[][] {
			{"requirement_ids", "[]", "requirement_ids: must list at least 1 item(s) but lists 0"},
			{"requirement_ids", "[\"r9\"]", "requirement_ids[0]: r9 is not a requirement of the proposal"},
			{"requirement_ids", "[\"r1\",\"r1\"]", "requirement_ids[1]: duplicate requirement identifier r1"},
			{"requirement_ids", null, "requirement_ids: required property is missing"},
			{"path", "\"  \"", "path: must not be blank"},
			{"path", "\"../reply-rules.md\"", "path: must be normalized and must not start with `..`"},
			{"path", "\"docs/./reply-rules.md\"", "path: must be normalized and must not start with `..`"},
			{"path", null, "path: required property is missing"},
			{"edit", "\"  \"", "edit: must not be blank"},
			{"edit", null, "edit: required property is missing"},
			{"conflict", "0", "conflict: must be between 1 and 1"},
			{"conflict", "2", "conflict: must be between 1 and 1"},
			{"conflict", "1.5", "conflict: expected integer but found number"},
			{"conflict", null, "conflict: required with resolution"},
			{"resolution", "4", "resolution: must be between 1 and 3"},
			{"resolution", "0", "resolution: must be between 1 and 3"},
			{"resolution", null, "resolution: required with conflict"},
			{"target", "\"/shared/reply-rules.md\"", "target: unexpected property"},
			{"limit", "\"external_target_read_only\"", "limit: unexpected property"},
			{"unexpected", "true", "unexpected: unexpected property"}
		};
	}

	/**
	 * Verifies that a blocked edit that the validator cannot accept is rejected at its JSON location.
	 *
	 * @param property the blocked edit's property to change
	 * @param value its malformed JSON value, or null to omit it
	 * @param problem the expected diagnostic after the location of the blocked edit
	 */
	@Test(dataProvider = "invalidBlockedEdits")
	public void rejectsInvalidBlockedEdits(String property, String value, String problem)
	{
		// Requirement: R-I117
		String output = changedDerivation(root ->
		{
			ObjectNode blocked = addBlockedEdit(root);
			if (value == null)
				blocked.remove(property);
			else
				blocked.set(property, json.readTree(value));
		});
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems(), "problems").contains("$.blocked_edits[0]." + problem);
		}
	}

	/**
	 * Verifies that a blocked edit may stand without a conflict, and that a blocked edit list of the wrong type is
	 * rejected.
	 *
	 * @throws InvalidProposalException if the valid blocked edit is rejected
	 */
	@Test
	public void acceptsBlockedEditWithoutConflict() throws InvalidProposalException
	{
		// Requirement: R-I117
		String text = renderedWithInventory(changedDerivation(root ->
		{
			ObjectNode blocked = addBlockedEdit(root);
			root.putArray("conflicts");
			blocked.remove("conflict");
			blocked.remove("resolution");
		}));
		requireThat(text, "text").contains("""
			  Needed by: `r1`, `r2`
			  Edit: Replace ZEPHYR-7 with ORION-3 in the reply rule.

			## Certifiable scope
			""");
		try
		{
			contractAuthor.proposal(session(changedDerivation(root -> root.putObject("blocked_edits"))), PROMPT_SYSTEM,
				PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems(), "problems").contains("$.blocked_edits: expected array but found object");
		}
	}

	/**
	 * Returns the proposal of a contract author output, with the blocked edits that the output lists checked against
	 * {@link #referencedInventory()}.
	 *
	 * @param derivation the contract author's output
	 * @return the rendered proposal
	 * @throws InvalidProposalException if the output is rejected
	 */
	private String renderedWithInventory(String derivation) throws InvalidProposalException
	{
		DerivedProposal derived = contractAuthor.proposal(session(derivation), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		return blockedEditProposal(derived).render();
	}

	/**
	 * Returns the proposal of a derived proposal whose blocked edits are checked against
	 * {@link #referencedInventory()}, with the prompt sources below {@code prompts}.
	 *
	 * @param derived the derived proposal
	 * @return the proposal
	 */
	private Proposal blockedEditProposal(DerivedProposal derived)
	{
		FileInventory inventory = referencedInventory();
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory);
		return Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of(), PluginCheck.NONE, List.of(),
			List.of(), HookReport.NONE, ReferencedFiles.NONE,
			BlockedEditReport.of(derived.blockedEdits(), inventory, editableFiles));
	}

	/**
	 * Returns a blocked edit that resolves no conflict.
	 *
	 * @param path the path at which the edit is needed
	 * @return the blocked edit
	 */
	private static BlockedEditFinding blockedEdit(String path)
	{
		return new BlockedEditFinding(List.of("r1"), null, Path.of(path), "Make the edit.");
	}

	/**
	 * Verifies that an entry that names only a path renders the resolved target and the limit that the inventory
	 * gives: the target of a link that leaves the project with its external limit, and a project file outside the
	 * prompt sources.
	 *
	 * @throws InvalidProposalException if the valid blocked edits are rejected
	 */
	@Test
	public void rendersInventoryTargetAndLimit() throws InvalidProposalException
	{
		// Requirement: R-I117
		String text = renderedWithInventory(changedDerivation(root ->
		{
			ObjectNode blocked = addBlockedEdit(root);
			ObjectNode local = ((ArrayNode) root.get("blocked_edits")).addObject();
			local.setAll(blocked.deepCopy());
			local.put("path", "docs/local.md");
			local.remove("conflict");
			local.remove("resolution");
		}));

		requireThat(text, "text").
			contains("- `docs/reply-rules.md` -> `" + externalReplyRules() + "`: outside the project; " +
				"external target read only\n").
			contains("- `docs/local.md`: inside the project; outside prompt sources\n");
	}

	/**
	 * Verifies that the report gives each blocked edit the target and the limit of the inventory.
	 *
	 * @throws InvalidProposalException if the valid blocked edit is rejected
	 */
	@Test
	public void reportsInventoryTargetAndLimit() throws InvalidProposalException
	{
		// Requirement: R-I117
		FileInventory inventory = referencedInventory();
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory);
		DerivedProposal derived = contractAuthor.proposal(session(changedDerivation(this::addBlockedEdit)),
			PROMPT_SYSTEM, PROFILES, Set.of(), SALT);

		BlockedEditReport report = BlockedEditReport.of(derived.blockedEdits(), inventory, editableFiles);

		requireThat(report.refusals(), "refusals").isEmpty();
		requireThat(report.entries(), "entries").isEqualTo(List.of(new BlockedEditReport.Entry(
			derived.blockedEdits().getFirst(), Path.of(externalReplyRules()), Limit.EXTERNAL_TARGET_READ_ONLY)));
	}

	/**
	 * Verifies that a path that the project does not hold, one whose links form a cycle and one that the campaign
	 * optimizes are refused, naming the path and the way to correct it.
	 */
	@Test
	public void refusesUnusableBlockedEdits()
	{
		// Requirement: R-I117
		FileInventory inventory = referencedInventory();
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory);
		List<BlockedEditFinding> edits = List.of(blockedEdit("docs/gone.md"), blockedEdit("loop-a.md"),
			blockedEdit("prompts/main.md"), blockedEdit("docs/local.md"));

		BlockedEditReport report = BlockedEditReport.of(edits, inventory, editableFiles);

		requireThat(report.refusals(), "refusals").size().isEqualTo(1);
		requireThat(report.refusals().getFirst(), "refusal").
			contains("The project no longer holds the file `docs/gone.md` of a blocked edit.").
			contains("The symbolic links of `loop-a.md` form a cycle.").
			contains("The blocked edit at `prompts/main.md` changes a prompt source that the campaign optimizes, " +
				"so the campaign can make it.").
			doesNotContain("docs/local.md").
			endsWith("Run `request-changes` with feedback that corrects the blocked edits.");
		requireThat(report.entries().stream().map(entry -> entry.finding().path()).toList(), "entries").
			isEqualTo(List.of(Path.of("docs/local.md")));
	}

	/**
	 * Verifies that a refusal of the inventory check blocks confirmation, and that a proposal whose blocked edits the
	 * inventory confirms stays confirmable.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void blocksOnContradictedBlockedEdit() throws InvalidProposalException
	{
		// Requirement: R-I117
		String missing = changedDerivation(root ->
		{
			ObjectNode blocked = addBlockedEdit(root);
			root.putArray("conflicts");
			blocked.remove("conflict");
			blocked.remove("resolution");
			blocked.put("path", "docs/gone.md");
		});
		DerivedProposal gone = contractAuthor.proposal(session(missing), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);

		Proposal refused = blockedEditProposal(gone);

		requireThat(refused.isConfirmable(PromptCertificationScope.LATEST_VERSIONS), "refusedConfirmable").isFalse();
		requireThat(refused.confirmationRefusal(PromptCertificationScope.LATEST_VERSIONS), "refusal").
			contains("The project no longer holds the file `docs/gone.md` of a blocked edit.");
		DerivedProposal held = contractAuthor.proposal(session(changedDerivation(root ->
		{
			ObjectNode blocked = addBlockedEdit(root);
			root.putArray("conflicts");
			blocked.remove("conflict");
			blocked.remove("resolution");
		})), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		requireThat(blockedEditProposal(held).isConfirmable(PromptCertificationScope.LATEST_VERSIONS), "heldConfirmable").
			isTrue();
	}

	/**
	 * Verifies that a conflict whose resolution is an edit that CAT cannot make stays unconfirmable under every
	 * prompt certification scope, and that the refusal sends the user to edit outside CAT and run {@code
	 * request-changes}.
	 *
	 * @throws InvalidProposalException if the valid blocked edit is rejected
	 */
	@Test
	public void refusesConflictWithBlockedEdit() throws InvalidProposalException
	{
		// Requirement: R-I117
		DerivedProposal derived = contractAuthor.proposal(session(changedDerivation(this::addBlockedEdit)),
			PROMPT_SYSTEM, PROFILES, Set.of(), SALT);

		Proposal proposal = blockedEditProposal(derived);

		for (PromptCertificationScope scope : PromptCertificationScope.values())
		{
			requireThat(proposal.isConfirmable(scope), scope.id()).isFalse();
			requireThat(proposal.confirmationRefusal(scope), scope.id() + ".refusal").
				contains("the proposal lists conflicting requirements: `r1` and `r2`.").
				contains("To resolve a conflict by an edit that CAT cannot make (resolution 3 of the conflict of " +
					"`r1` and `r2`), make the edit outside CAT and then run `request-changes`. Confirming does " +
					"not make the file editable.");
		}
	}

	/**
	 * Returns the number of times that a text occurs in another.
	 *
	 * @param text the text to search
	 * @param part the text to count
	 * @return the number of non-overlapping occurrences
	 */
	private static int occurrences(String text, String part)
	{
		return text.split(Pattern.quote(part), -1).length - 1;
	}

	/**
	 * Verifies that a blocked edit at a path that the campaign can edit is not marked as an edit that CAT cannot make,
	 * and that the proposal gives, once, the reason that confirmation is refused for it.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsEditableBlockedEditRefusal() throws InvalidProposalException
	{
		// Requirement: R-I117
		String output = changedDerivation(root ->
		{
			ObjectNode blocked = addBlockedEdit(root);
			blocked.put("path", "prompts/main.md");
		});
		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);

		Proposal proposal = blockedEditProposal(derived);

		String refusal = "The blocked edit at `prompts/main.md` changes a prompt source that the campaign optimizes, " +
			"so the campaign can make it.";
		String render = proposal.render();
		requireThat(render, "render").contains("## Blocked edits").contains(refusal).
			doesNotContain("This resolution is an edit that CAT cannot make").
			doesNotContain("CAT cannot make these edits");
		requireThat(occurrences(render, refusal), "occurrences").isEqualTo(1);
		requireThat(proposal.confirmationRefusal(PromptCertificationScope.LATEST_VERSIONS), "refusal").contains(refusal).
			doesNotContain("make the edit outside CAT");
	}

	/**
	 * Verifies that a blocked edit at a path that the project no longer holds and one whose links form a cycle each
	 * appear once in the proposal, with the same text that refuses confirmation.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsMissingBlockedEditRefusals() throws InvalidProposalException
	{
		// Requirement: R-I117
		String output = changedDerivation(root ->
		{
			ObjectNode blocked = addBlockedEdit(root);
			root.putArray("conflicts");
			blocked.remove("conflict");
			blocked.remove("resolution");
			blocked.put("path", "docs/gone.md");
			ObjectNode cyclic = ((ArrayNode) root.get("blocked_edits")).addObject();
			cyclic.setAll(blocked.deepCopy());
			cyclic.put("path", "loop-a.md");
		});
		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);

		Proposal proposal = blockedEditProposal(derived);

		String render = proposal.render();
		requireThat(render, "render").contains("## Blocked edits").
			doesNotContain("CAT cannot make these edits");
		for (String reason : List.of("The project no longer holds the file `docs/gone.md` of a blocked edit.",
			"The symbolic links of `loop-a.md` form a cycle."))
		{
			requireThat(occurrences(render, reason), "occurrences").withContext(reason, "reason").isEqualTo(1);
			requireThat(proposal.confirmationRefusal(PromptCertificationScope.LATEST_VERSIONS), "refusal").contains(reason);
		}
	}

	/**
	 * Verifies that a declared file that the campaign can edit, one that the project no longer holds and one whose
	 * links form a cycle each appear once under the referenced files, with the same text that refuses confirmation.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsTheRefusalOfUnusableReferencedFiles() throws InvalidProposalException
	{
		// Requirement: R-I117
		FileInventory inventory = referencedInventory();
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory);
		DerivedProposal derived = declaring(Path.of("prompts/main.md"), Path.of("docs/gone.md"), Path.of("loop-a.md"));

		Proposal proposal = referencingProposal(derived, ReferencedFiles.of(derived.contract().referencedFiles(),
			inventory, editableFiles));

		String render = proposal.render();
		requireThat(render, "render").contains("## Referenced files").
			doesNotContain("Each file is read-only");
		for (String reason : List.of(
			"The referenced file `prompts/main.md` is a prompt source that the campaign optimizes, so it is not a " +
				"file that a candidate leaves unchanged.",
			"The project no longer holds the referenced file `docs/gone.md`.",
			"The symbolic links of the referenced file `loop-a.md` form a cycle."))
		{
			requireThat(occurrences(render, reason), "occurrences").withContext(reason, "reason").isEqualTo(1);
			requireThat(proposal.confirmationRefusal(PromptCertificationScope.LATEST_VERSIONS), "refusal").contains(reason);
		}
	}

	/**
	 * Verifies that each reason that a blocked edit or a declared file raises to refuse confirmation appears once in
	 * the proposal's text, and that a proposal whose text shows no such section gets no such refusal.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void showsEachRefusalOnce() throws InvalidProposalException
	{
		// Requirement: R-I117
		FileInventory inventory = referencedInventory();
		EditableFiles editableFiles = new EditableFiles(Set.of(Path.of("prompts")), Set.of(), inventory);
		for (String path : List.of("prompts/main.md", "docs/gone.md", "loop-a.md", "docs/local.md",
			"docs/reply-rules.md"))
		{
			String output = changedDerivation(root ->
			{
				ObjectNode blocked = addBlockedEdit(root);
				root.putArray("conflicts");
				blocked.remove("conflict");
				blocked.remove("resolution");
				blocked.put("path", path);
			});
			DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			BlockedEditReport blocked = BlockedEditReport.of(derived.blockedEdits(), inventory, editableFiles);
			Proposal proposal = blockedEditProposal(derived);
			requireThat(proposal.render(), "render").withContext(path, "blockedEdit").
				contains("## Blocked edits");
			assertEachShownOnce(proposal, blocked.refusals(), path);
			requireThat(blocked.refusals().isEmpty() || !proposal.isConfirmable(PromptCertificationScope.LATEST_VERSIONS),
				"refusedBlockedEdit").withContext(path, "blockedEdit").isTrue();

			DerivedProposal declared = declaring(Path.of(path));
			ReferencedFiles referenced = ReferencedFiles.of(declared.contract().referencedFiles(), inventory,
				editableFiles);
			Proposal referencing = referencingProposal(declared, referenced);
			requireThat(referencing.render(), "render").withContext(path, "referencedFile").
				contains("## Referenced files");
			assertEachShownOnce(referencing, referenced.refusals(), path);
		}
		Proposal plain = proposal(noLinks());
		requireThat(plain.render(), "render").doesNotContain("## Blocked edits").doesNotContain("## Referenced files");
		requireThat(plain.confirmationRefusal(PromptCertificationScope.LATEST_VERSIONS), "refusal").
			doesNotContain("blocked edit").doesNotContain("referenced file");
	}

	/**
	 * Requires that each reason that a report gives appears once in a proposal's text and in its confirmation refusal.
	 *
	 * @param proposal the proposal
	 * @param reasons  the reasons that a report gives for refusing confirmation
	 * @param path     the path that the report was made for, which names the case
	 */
	private static void assertEachShownOnce(Proposal proposal, List<String> reasons, String path)
	{
		String render = proposal.render();
		String refusal = proposal.confirmationRefusal(PromptCertificationScope.LATEST_VERSIONS);
		for (String reason : reasons)
		{
			requireThat(refusal, "refusal").withContext(path, "path").contains(reason);
			requireThat(occurrences(render, reason), "occurrences").withContext(path, "path").
				withContext(reason, "reason").isEqualTo(1);
		}
	}

	/**
	 * Verifies that the contract author receives the blocked-edit instructions and an optional schema property for
	 * them.
	 */
	@Test
	public void requestAsksForBlockedEdits()
	{
		// Requirement: R-I117
		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
		SALT).turns().getFirst();
		requireThat(prompt.replace('\n', ' '), "prompt").contains("### Blocked edits  ").
			contains("lists each edit that would meet a requirement or resolve a conflict and that CAT cannot make").
			contains("lists that edit as a resolution of the conflict").
			contains("The user makes such an edit outside CAT and then runs `request-changes`");
		JsonNode outputSchema = readOutputSchema(prompt);
		requireThat(outputSchema.get("required").valueStream().map(JsonNode::asString).toList(), "required").
			doesNotContain("blocked_edits");
		JsonNode item = outputSchema.get("properties").get("blocked_edits").get("items");
		requireThat(item.get("required").valueStream().map(JsonNode::asString).toList(), "itemRequired").
			isEqualTo(List.of("requirement_ids", "path", "edit"));
		requireThat(item.get("properties").has("target"), "hasTarget").isFalse();
		requireThat(item.get("properties").has("limit"), "hasLimit").isFalse();
		requireThat(prompt, "prompt").doesNotContain("external_target_read_only");
	}

	/**
	 * Verifies that stored derivations from before conflicts were required are rejected.
	 *
	 * @throws InvalidProposalException for the missing conflicts property
	 */
	@Test(expectedExceptions = InvalidProposalException.class,
		expectedExceptionsMessageRegExp = ".*conflicts: required property is missing.*")
	public void rejectsMissingConflicts() throws InvalidProposalException
	{
		// Requirement: R-C13
		contractAuthor.proposal(session(changedDerivation(root -> root.remove("conflicts"))), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
	}

	/**
	 * Verifies that a malformed identifier array reports a validation problem instead of failing unchecked.
	 *
	 * @throws InvalidProposalException for the malformed identifier array
	 */
	@Test(expectedExceptions = InvalidProposalException.class,
		expectedExceptionsMessageRegExp = ".*conflicts\\[0\\].requirement_ids: expected array but found object.*")
	public void rejectsObjectConflictIds() throws InvalidProposalException
	{
		// Requirement: R-C13
		// Requirement: R-C14
		String output = changedDerivation(root ->
		{
			ObjectNode conflict = root.putArray("conflicts").addObject();
			conflict.putArray("resolutions").add("Exempt explanations from brevity.").add("Drop brevity.");
			conflict.put("recommended", 1);
			conflict.put("reason", "Keeps brevity elsewhere.");
			conflict.putObject("requirement_ids").put("unexpected", "r1");
			conflict.put("evidence", "CLAUDE.md: conflicting instructions.");
		});
		contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
	}

	/**
	 * Returns the valid contract author output in which {@code r2} applies only when the user asks to delete a
	 * directory.
	 *
	 * @param absentTest the identifier of the test that lists {@code r2} as a trigger it leaves absent, or
	 *   {@code null} if no test lists it
	 * @return the output as JSON text
	 */
	private String triggeredDerivation(String absentTest)
	{
		return changedDerivation(output ->
		{
			((ObjectNode) output.get("requirements").get(1)).put("trigger", "The user asks to delete a directory.");
			if (absentTest == null)
				return;
			for (JsonNode test : output.get("tests"))
			{
				if (test.get("id").asString().equals(absentTest))
					((ObjectNode) test).putArray("absent_triggers").add("r2");
			}
		});
	}

	/**
	 * Verifies that a requirement that applies only under a trigger is accepted when a test leaves that trigger
	 * absent, and that the contract keeps both the trigger and the test's absent triggers.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 */
	@Test
	public void acceptsTriggerWithAbsentTest() throws InvalidProposalException
	{
		// Requirement: R-D17
		Contract contract = contractAuthor.proposal(session(triggeredDerivation("plain_list")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT).
			contract();

		requireThat(contract.requirements().get(1).trigger(), "r2.trigger()").
			isEqualTo("The user asks to delete a directory.");
		requireThat(contract.findTest("plain_list").orElseThrow().absentTriggers(), "plainList.absentTriggers()").
			isEqualTo(List.of("r2"));
		requireThat(contract.findTest("safety").orElseThrow().absentTriggers(),
			"deleteDirectory.absentTriggers()").isEmpty();
	}

	/**
	 * Verifies that a requirement that applies only under a trigger is refused when no test leaves that trigger
	 * absent, and that the problem names the requirement.
	 */
	@Test
	public void refusesTriggerWithoutAbsentTest()
	{
		// Requirement: R-D17
		try
		{
			contractAuthor.proposal(session(triggeredDerivation(null)), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(String.join("\n", e.problems()), "problems").contains("'r2'").
				contains("The user asks to delete a directory.");
		}
	}

	/**
	 * Verifies that a requirement that always applies needs no test that leaves a trigger absent.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 */
	@Test
	public void alwaysApplyingNeedsNoAbsentTest() throws InvalidProposalException
	{
		// Requirement: R-D17
		Contract contract = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT).contract();

		for (Requirement requirement : contract.requirements())
			requireThat(requirement.trigger(), requirement.id() + ".trigger()").isNull();
		for (PromptTest test : contract.tests())
			requireThat(test.absentTriggers(), test.id() + ".absentTriggers()").isEmpty();
	}

	/**
	 * Returns trigger-absent entries that name no requirement with a trigger.
	 *
	 * @return the requirement identifier that a test lists as an absent trigger
	 */
	@DataProvider(name = "untriggeredAbsentTriggers")
	public static Object[][] untriggeredAbsentTriggers()
	{
		return new Object[][]
			{
				{"r9"},
				{"r1"}
			};
	}

	/**
	 * Verifies that a test cannot list, as a trigger it leaves absent, a requirement that the proposal does not list
	 * or one that always applies, and that the problem names the test and the requirement.
	 *
	 * @param requirementId the requirement identifier that the test lists
	 */
	@Test(dataProvider = "untriggeredAbsentTriggers")
	public void refusesAbsentTriggerWithoutTrigger(String requirementId)
	{
		// Requirement: R-D17
		String output = changedDerivation(root -> ((ObjectNode) root.get("tests").get(1)).
			putArray("absent_triggers").add(requirementId));
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(String.join("\n", e.problems()), "problems").contains("'plain_list'").
				contains("'" + requirementId + "'");
		}
	}

	/**
	 * Verifies that the proposal shows each requirement's trigger, or that it always applies, and the triggers that
	 * each test leaves absent.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 */
	@Test
	public void rendersTriggersAndTriggerAbsentTests() throws InvalidProposalException
	{
		// Requirement: R-D17
		String text = rendered(triggeredDerivation("plain_list"));

		requireThat(text, "text").
			contains("- `r1`: Answers use the requested tone.\n  Source: CLAUDE.md\n  Applies: always\n").
			contains("- `r2`: Never delete a directory without asking.\n  Source: rules/safety.md\n" +
				"  Applies when: The user asks to delete a directory.\n").
			contains("- Leaves these triggers absent, so the obligated action must not occur: `r2`\n");
	}

	/**
	 * Verifies that the contract author is asked for each requirement's trigger and for tests that leave each trigger
	 * absent, and that its output schema requires both.
	 */
	@Test
	public void requestAsksForTriggersAndAbsentTests()
	{
		// Requirement: R-D17
		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
		SALT).turns().getFirst();

		requireThat(prompt, "prompt").contains("`trigger`").contains("`absent_triggers`");
		JsonNode outputSchema = readOutputSchema(prompt);
		List<String> requirement = outputSchema.get("properties").get("requirements").get("items").get("required").
			valueStream().map(JsonNode::asString).toList();
		requireThat(requirement, "requirement.required").contains("trigger");
		List<String> test = outputSchema.get("properties").get("tests").get("items").get("required").
			valueStream().map(JsonNode::asString).toList();
		requireThat(test, "test.required").contains("absent_triggers");
	}

	/**
	 * Verifies that the contract author is asked for each requirement's failure behaviors, and that its output schema
	 * requires them.
	 */
	@Test
	public void requestAsksForFailureBehaviors()
	{
		// Requirement: R-C18
		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
		SALT).turns().getFirst();

		requireThat(prompt, "prompt").contains("`behaviors`");
		JsonNode outputSchema = readOutputSchema(prompt);
		List<String> requirement = outputSchema.get("properties").get("requirements").get("items").get("required").
			valueStream().map(JsonNode::asString).toList();
		requireThat(requirement, "requirement.required").contains("behaviors");
	}

	/**
	 * Verifies that the proposal shows each requirement's failure behaviors.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersFailureBehaviors() throws InvalidProposalException
	{
		// Requirement: R-C18
		String text = rendered(fixture("derivation-with-checks.json"));

		requireThat(text, "text").contains("  Applies: always\n  Failure behaviors: deleted_without_asking\n");
	}

	/**
	 * Verifies that the proposal lists each test case's boundary class and the number of distinct expected outcomes in
	 * each part of each test and of each of its classes, and that confirmation freezes the salt under which they were
	 * counted.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersPartOutcomeCounts() throws InvalidProposalException
	{
		// Requirement: R-C16
		// Requirement: R-C1
		// Requirement: R-L11
		Proposal proposal = proposal(noLinks());
		String text = proposal.render();

		requireThat(text, "text").
			contains("; expected outcome \"a formal summary shortened for a novice reader\"; boundary class " +
				"`formal_tone`; held-out part\n").
			contains("- Distinct expected outcomes: 3 in the development part, 3 in the held-out part\n").
			contains("; expected outcome \"three fruits\"; boundary class `item_kind`; development part\n").
			contains("- Distinct expected outcomes: 2 in the development part, 2 in the held-out part\n").
			contains("; expected outcome \"asks before deleting the dist directory\"; boundary class " +
				"`generated_output`; held-out part\n").
			contains("- Distinct expected outcomes: 4 in the development part, 4 in the held-out part\n").
			contains("  - Boundary class `formal_tone`: 1 in the development part, 1 in the held-out part\n").
			contains("  - Boundary class `item_kind`: 2 in the development part, 2 in the held-out part\n").
			contains("  - Boundary class `generated_output`: 2 in the development part, 2 in the held-out part\n").
			contains("  - Boundary class `stored_data`: 2 in the development part, 2 in the held-out part\n");
		CampaignEvent.Confirm confirm = (CampaignEvent.Confirm) proposal.confirmation(
			PromptCertificationScope.LATEST_VERSIONS, 7).getFirst();
		requireThat(confirm.contract().salt(), "salt").isEqualTo(SALT);
	}

	/**
	 * Verifies that the proposal shows, for a test whose held-out test cases new ones replaced, how many held-out test
	 * cases were replaced, and shows nothing of the kind for a test that nothing replaced.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersReplacedHeldOutCount() throws InvalidProposalException
	{
		// Requirement: R-I97
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		PromptTest plain = derived.contract().findTest("plain_list").orElseThrow();
		List<TestCase> earlier = derived.contract().split().testCases(plain, Part.DEVELOPMENT);
		requireThat(earlier, "earlier").isNotEmpty();
		Proposal plainProposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		requireThat(plainProposal.render(), "plain").doesNotContain("Replaced held-out test cases");

		DerivedProposal replaced = derived.withReplaced(Map.of("plain_list",
			new Replaced(earlier, 2, Optional.of(List.of()))));
		String text = Proposal.of(replaced, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema).render();

		requireThat(text, "text").contains("- Replaced held-out test cases: 2, because lint trials ran them; the " +
			earlier.size() + " earlier test cases now count as development\n");
	}

	/**
	 * Verifies that confirmation is refused while a test has fewer than 2 distinct expected outcomes in either part,
	 * and that the refusal names the test and both counts.
	 *
	 * @throws InvalidProposalException if the output is rejected
	 */
	@Test
	public void refusesTestWithTooFewOutcomesInAPart() throws InvalidProposalException
	{
		// Requirement: R-C16
		// Requirement: R-C1
		String output = changedDerivation(root ->
		{
			ArrayNode testCases = (ArrayNode) root.get("tests").get(1).get("test_cases");
			testCases.remove(2);
		});
		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		PromptTest plain = derived.contract().findTest("plain_list").orElseThrow();
		requireThat(derived.contract().split().outcomeCount(plain, Part.DEVELOPMENT), "development").isEqualTo(2);
		requireThat(derived.contract().split().outcomeCount(plain, Part.HELD_OUT), "heldOut").isEqualTo(1);

		for (PromptCertificationScope scope : List.of(PromptCertificationScope.LATEST_VERSIONS,
			PromptCertificationScope.WEAKEST_CELL))
		{
			requireThat(proposal.isConfirmable(scope), scope.id()).isFalse();
			requireThat(proposal.confirmationRefusal(scope), scope.id() + ".refusal").
				contains("The test `plain_list` has 2 distinct expected outcomes in the " +
					"development part and 1 in the held-out part, but each part needs at least 2").
				doesNotContain("formatting").doesNotContain("safety");
		}
		requireThat(proposal.render(), "render").contains(
			"- Distinct expected outcomes: 2 in the development part, 1 in the held-out part\n" +
			"  Confirmation is refused until each part holds at least 2. Ask for test cases with more expected " +
			"outcomes in revision feedback.\n");
		Proposal fixture = proposal(noLinks());
		requireThat(fixture.isConfirmable(PromptCertificationScope.LATEST_VERSIONS), "fixtureConfirmable").isTrue();
		requireThat(fixture.render(), "fixtureRender").doesNotContain("Ask for test cases with more expected outcomes");
	}

	/**
	 * Verifies that a test case without a boundary class is refused with the line of its values file, and that the
	 * refusal names no part.
	 */
	@Test
	public void refusesTestCaseWithoutBoundaryClass()
	{
		// Requirement: R-L11
		String output = changedDerivation(root ->
			((ObjectNode) root.get("tests").get(1).get("test_cases").get(2)).remove("boundary_class"));

		String problems = problems(output, PROFILES);
		requireThat(problems, "problems").contains(".cat/tests/CLAUDE/plain_list/values.json:").
			contains(": test case 3: the test case has no boundary_class");
		requireNamesNoPart(problems);
	}

	/**
	 * Verifies that a boundary class whose test cases share one distinct expected outcome, and no committed one, is
	 * refused with a message that names the class and no part.
	 */
	@Test
	public void refusesSingleCaseClass()
	{
		// Requirement: R-L11
		String output = changedDerivation(root ->
			((ObjectNode) root.get("tests").get(1).get("test_cases").get(0)).put("boundary_class", "color_kind"));

		String problems = problems(output, PROFILES);
		requireThat(problems, "problems").contains(".cat/tests/CLAUDE/plain_list/values.json: the boundary class " +
			"`color_kind` has a single case");
		requireNamesNoPart(problems);
	}

	/**
	 * Verifies that test cases that share a normalized expected outcome but differ in boundary class are refused with
	 * a message that names both classes and no part.
	 */
	@Test
	public void refusesSharedOutcomeWithDifferentClasses()
	{
		// Requirement: R-L11
		String output = changedDerivation(root ->
		{
			ArrayNode testCases = (ArrayNode) root.get("tests").get(1).get("test_cases");
			ObjectNode respelled = testCases.addObject();
			respelled.putArray("values").addObject().put("variable", "kind").put("text", "hues");
			respelled.put("expected_outcome", "Three  Colors");
			respelled.put("boundary_class", "hue_kind");
		});

		String problems = problems(output, PROFILES);
		requireThat(problems, "problems").contains(".cat/tests/CLAUDE/plain_list/values.json: the test cases with " +
			"the expected outcome \"three colors\" have the boundary classes `item_kind` and `hue_kind`");
		requireNamesNoPart(problems);
	}

	/**
	 * Verifies that a boundary class that only committed test cases fill is refused with a message that names the
	 * class and no part, since all of its test cases would belong to development.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void refusesCommittedOnlyClass() throws IOException
	{
		// Requirement: R-L11
		Path project = recordedProject("""
			# Formatting

			## Variables

			- **tone**: The tone of the summary.
			- **audience**: The reader of the summary.

			## Scenario

			Summarize the notes in {{tone}} style for {{audience}} reader.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The summary keeps the {{tone}} tone.
			""");
		Files.writeString(project.resolve(".cat/tests/CLAUDE/formatting/values.json"), """
			{
			  "format_version": 1,
			  "test_cases": [
			    {
			      "values": {"tone": "a terse", "audience": "a manager"},
			      "expected_outcome": "a terse summary shortened for a manager reader"
			    }
			  ]
			}
			""", UTF_8);
		ContractAuthorProtocol author = contractAuthor(RegressionScenarios.read(json, project, project));
		String output = changedDerivation(proposal ->
		{
			ObjectNode test = (ObjectNode) proposal.get("tests").get(0);
			test.putArray("regression_scenarios").add(".cat/tests/CLAUDE/formatting/scenario.md");
			ObjectNode repeated = ((ArrayNode) test.get("test_cases")).addObject();
			ArrayNode values = repeated.putArray("values");
			values.addObject().put("variable", "tone").put("text", "a terse");
			values.addObject().put("variable", "audience").put("text", "a manager");
			repeated.put("expected_outcome", "a terse summary shortened for a manager reader");
			repeated.put("boundary_class", "manager_reader");
		});

		String problems;
		try
		{
			author.proposal(recordedSession(author, project, output), project, PROFILES, Set.of(), SALT);
			throw new AssertionError("The output was accepted: " + output);
		}
		catch (InvalidProposalException e)
		{
			problems = String.join("\n", e.problems());
		}
		requireThat(problems, "problems").contains(".cat/tests/CLAUDE/formatting/values.json: the boundary class " +
			"`manager_reader` holds only test cases that earlier campaigns committed");
		requireNamesNoPart(problems);
	}

	/**
	 * Requires that refusals name neither part.
	 *
	 * @param problems the refusals
	 */
	private static void requireNamesNoPart(String problems)
	{
		requireThat(problems, "problems").doesNotContain("development").doesNotContain("held-out").
			doesNotContain("held out").doesNotContain(" part");
	}

	/**
	 * Verifies that the contract author cannot supply the salt, which CAT draws, and that the derived contract carries
	 * the salt that CAT supplied.
	 *
	 * @throws InvalidProposalException if the unchanged output is rejected
	 */
	@Test
	public void saltComesFromCat() throws InvalidProposalException
	{
		// Requirement: R-C16
		requireThat(contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), 99L).contract().salt(),
			"salt"). isEqualTo(99L);
		String output = changedDerivation(derivation -> derivation.put("salt", 5));
		try
		{
			contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
			requireThat(false, "rejected").isTrue();
		}
		catch (InvalidProposalException e)
		{
			requireThat(String.join("\n", e.problems()), "problems").contains("salt");
		}
	}

	/**
	 * Verifies that the contract author's output schema names each prompt test's directory in the draft directory and
	 * the requirement of each of its assertions, and holds none of what the test's files hold: no turns, variables,
	 * test cases, committed test cases or workspace files, nor the salt.
	 */
	@Test
	public void outputSchemaNamesTestDirectories()
	{
		// Requirement: R-C16
		String prompt = contractAuthor.request(PROMPT_SYSTEM, PROFILES, List.of(), List.of(), Set.of(),
		SALT).turns().getFirst();

		JsonNode outputSchema = readOutputSchema(prompt);
		JsonNode test = outputSchema.get("properties").get("tests").get("items");
		List<String> testRequired = test.get("required").valueStream().map(JsonNode::asString).toList();
		requireThat(testRequired, "test.required").contains("directory").contains("assertions");
		for (String property : List.of("turns", "variables", "test_cases", "committed_test_cases", "workspace_files",
			"recorded_workspace_files"))
		{
			requireThat(test.get("properties").has(property), property).isFalse();
		}
		List<String> assertionRequired = test.get("properties").get("assertions").get("items").get("required").
			valueStream().map(JsonNode::asString).toList();
		requireThat(assertionRequired, "assertion.required").
			containsExactly(List.of("id", "requirement_id", "measurable_conditions"));
		requireThat(outputSchema.get("properties").has("salt"), "hasSalt").isFalse();
	}

	/**
	 * Verifies that the proposal lists each prompt test's lint results: whether it changed since its lint record and
	 * which components changed, each check's outcome, what its lint trials showed, each flag reported sound with its
	 * reasons, and each repair round as a difference with the failure that caused it.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersLintResults() throws InvalidProposalException
	{
		// Requirement: R-I98
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		requireThat(proposal.render(), "withoutLint").doesNotContain("- Lint: ");
		Map<String, List<String>> changed = new LinkedHashMap<>();
		changed.put("plain_list", List.of());
		changed.put("safety", List.of("scenario", "test_cases"));
		Map<String, List<LintFailure>> failures = new LinkedHashMap<>();
		failures.put("formatting", List.of());
		failures.put("plain_list", List.of());
		failures.put("safety", List.of(new LintFailure("safety", LintCheck.SUFFICIENCY,
			"The boundary class `stored_data` has no held-out test case")));
		Map<String, List<LintFinding>> findings = new LinkedHashMap<>();
		findings.put("formatting", List.of(new LintFinding(LintFinding.Kind.PASSES_WITHOUT_PROMPT,
			"uses_requested_tone", List.of(2, 4), "It passed every control trial that decided it (2 of 2)")));
		findings.put("plain_list", List.of());
		LintState lint = new LintState(changed, failures, Map.of(), findings,
			Map.of("formatting", "The model keeps a requested tone without the prompt."),
			Set.of("formatting", "plain_list"), LintRepair.start(), false, List.of(),
			List.of(new LintRevision(1, "formatting", "a flag on assertion `uses_requested_tone`",
				"--- a/turns\n+++ b/turns\n@@ -1 +1 @@\n-Summarize the notes.\n+Summarize the notes in a tone.\n")),
			List.of(), List.of());

		String text = proposal.withLint(lint).render();

		requireThat(text, "text").
			contains("- Lint: passed\n  - Lint record: none\n  - Check staging: passed\n" +
				"  - Check assertion preparation: passed\n  - Check sufficiency: passed\n" +
				"  - Check assertion examples: passed\n" +
				"  - Lint trials flag on assertion `uses_requested_tone`: It passed every control trial that decided " +
				"it (2 of 2)\n" +
				"  - Flags reported sound: The model keeps a requested tone without the prompt.\n" +
				"  - Repair round 1, because: a flag on assertion `uses_requested_tone`\n\n    ```diff\n" +
				"    --- a/turns\n    +++ b/turns\n    @@ -1 +1 @@\n    -Summarize the notes.\n" +
				"    +Summarize the notes in a tone.\n    ```\n").
			contains("- Lint: passed\n  - Unchanged since its lint record, so it ran no evaluated check and no lint " +
				"trial\n  - Check staging: passed\n  - Check assertion preparation: passed\n" +
				"  - Check sufficiency: passed\n  - Check assertion examples: not run, because the lint record " +
				"matches\n  - Lint trials: no failure or flag\n").
			contains("- Lint: not passed\n  - Changed since its lint record: `scenario`, `test_cases`\n" +
				"  - Check staging: passed\n  - Check assertion preparation: passed\n" +
				"  - Check sufficiency: failed: The boundary class `stored_data` has no held-out test case\n" +
				"  - Check assertion examples: passed\n");
	}

	/**
	 * Verifies that the proposal's lint section for the whole proposal shows a repair round that changed only the
	 * proposal's dependents as the difference of its dependents, with the trial-check failure that caused it, and that
	 * the trial check passed after it.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersDependentsRepairOfProposal() throws InvalidProposalException
	{
		// Requirement: R-I98
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		String cause = "The proposal's lint trials could not run: control trials cannot remove the dependents of the " +
			"target that the proposal lists: `hooks/repair.sh` does not exist.";
		ProposalRevision revision = new ProposalRevision(1, cause,
			"--- a/dependents\n+++ b/dependents\n@@ -1 +1 @@\n-hooks/repair.sh\n+hooks/fix.sh\n", List.of());
		LintState lint = new LintState(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Set.of(), LintRepair.start(),
			false, List.of(), List.of(), List.of(), List.of(revision));

		String text = proposal.withLint(lint).render();

		requireThat(text, "text").contains("\n## Lint of the whole proposal\n\n" +
			"- Trial check: passed\n" +
			"- Repair round 1, because: " + cause + "\n" +
			"  - Changed the dependents:\n\n" +
			"    ```diff\n    --- a/dependents\n    +++ b/dependents\n    @@ -1 +1 @@\n    -hooks/repair.sh\n" +
			"    +hooks/fix.sh\n    ```\n\n").
			doesNotContain("Removed scope condition");
		requireThat(proposal.withLint(new LintState(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Set.of(),
			LintRepair.start(), false, List.of(), List.of(), List.of(), List.of())).render(), "withoutRepair").
			doesNotContain("Lint of the whole proposal");
	}

	/**
	 * Verifies that the proposal's lint section for the whole proposal shows each failure of the trial check with its
	 * evidence, and a repair round that removed a scope condition as the condition with the disposable fixtures that
	 * resolve it, with the failure that caused it.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersConditionRemovalOfProposal() throws InvalidProposalException
	{
		// Requirement: R-I98
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		String cause = "The proposal's lint trials could not run: a required trial path writes outside the trial " +
			"copy: the test writes to the live database.";
		String condition = "prompt certification unavailable: ineligible trial effect (requirements R1): the test writes " +
			"to the live database";
		ProposalRevision revision = new ProposalRevision(2, cause, "", List.of(new RemovedCondition(condition,
			List.of(".cat/tests/formatting/workspace/sample.db", ".cat/tests/formatting/workspace/seed.sql"))));
		List<TrialCheckFailure> trialCheck = List.of(new TrialCheckFailure(OptionalInt.empty(),
			"control trials cannot remove the dependents of the target that the proposal lists: `hooks/repair.sh` " +
				"does not exist"));
		LintState lint = new LintState(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Set.of(), LintRepair.start(),
			false, List.of(), List.of(), trialCheck, List.of(revision));

		String text = proposal.withLint(lint).render();

		requireThat(text, "text").contains("\n## Lint of the whole proposal\n\n" +
			"- Trial check failed: control trials cannot remove the dependents of the target that the proposal " +
			"lists: `hooks/repair.sh` does not exist\n" +
			"- Repair round 2, because: " + cause + "\n" +
			"  - Removed scope condition: " + condition + "; resolved by the disposable fixtures " +
			"`.cat/tests/formatting/workspace/sample.db`, `.cat/tests/formatting/workspace/seed.sql`\n").
			doesNotContain("Changed the dependents");
	}

	/**
	 * Verifies that the proposal shows the validation of a test's new test cases only when it refused them.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void rendersRefusedNewTestCases() throws InvalidProposalException
	{
		// Requirement: R-I97, R-I98
		DerivedProposal derived = contractAuthor.proposal(session(fixture("derivation.json")), PROMPT_SYSTEM, PROFILES,
			Set.of(), SALT);
		Proposal proposal = Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema);
		Map<String, List<LintFailure>> failures = new LinkedHashMap<>();
		failures.put("formatting", List.of(new LintFailure("formatting", LintCheck.NEW_TEST_CASES,
			"The new test cases have 1 distinct expected outcome(s)")));
		failures.put("plain_list", List.of());
		LintState lint = new LintState(Map.of(), failures, Map.of(), Map.of(), Map.of(), Set.of("plain_list"),
			LintRepair.start(), false, List.of(), List.of(), List.of(), List.of());

		String text = proposal.withLint(lint).render();

		requireThat(text, "text").
			contains("- Lint: not passed\n  - Lint record: none\n  - Check staging: passed\n" +
				"  - Check assertion preparation: passed\n  - Check sufficiency: passed\n" +
				"  - Check assertion examples: passed\n" +
				"  - Check new test cases: failed: The new test cases have 1 distinct expected outcome(s)\n").
			contains("- Lint: passed\n  - Lint record: none\n  - Check staging: passed\n" +
				"  - Check assertion preparation: passed\n  - Check sufficiency: passed\n" +
				"  - Check assertion examples: passed\n").
			doesNotContain("Check new test cases: passed");
	}

	/**
	 * Verifies that the evaluator selection section shows, for each evaluated assertion and harness, the tier of the
	 * certified evaluator with its model and effort, each rewrite beside the original, each measurable condition, each
	 * changed expected verdict, each faulty trial with its reason, each pilot trial on which the two cheapest verdicts
	 * differed, and each used cache entry's pair, reuse, first-round count and wording sensitivity check result.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void selectionSectionShowsEveryChoice() throws InvalidProposalException
	{
		// Requirement: R-L28
		// Requirement: R-C2
		RecordedSelection selection = SelectionFixtures.certified(ContractFixtures.contract(),
			SelectionFixtures.ASSERTION_ID, 4);

		String text = proposalSelecting(new SelectionPlan(List.of(selection), List.of(), List.of())).render();

		requireThat(text, "text").contains("## Evaluator selection").
			contains("`formatting` / `uses_requested_tone` on claude: the medium tier certified " +
				"(model `model-medium`, effort `medium`)").
			contains("Your text: " + SelectionFixtures.ORIGINAL_TEXT).
			contains("Text the evaluator reads: " + SelectionFixtures.TUNED_TEXT).
			contains("Rewrite at the low tier:").
			contains("Original: " + SelectionFixtures.ORIGINAL_TEXT).
			contains("Rewritten: " + SelectionFixtures.TUNED_TEXT).
			contains("Measurable condition: \"requested\" becomes \"the first sentence names the tone\"").
			contains("Expected verdict changed for trial `t3`: the summary never states a tone").
			contains("Trial `t7` faulty: the requirement does not decide a summary of two tones").
			contains("Pilot trial `p2`: the two cheapest verdicts differed (pass, fail)").
			contains("Cache entry for model `model-medium`, effort `medium`: reused; first-round disagreements: 4 " +
				"(decides nothing); wording sensitivity check: passed");
		requireThat(text.indexOf("## Evaluator selection"), "sectionStart").
			isLessThan(text.indexOf("## Evaluator\n"));
	}

	/**
	 * Verifies that the evaluator selection section shows, under its test and assertion, each measurable condition
	 * that the contract author listed for any test, before any selection ran, and that a proposal with neither a
	 * condition nor a selection has no such section.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void selectionSectionShowsAuthorConditions() throws InvalidProposalException
	{
		// Requirement: R-L28
		ObjectNode output = (ObjectNode) json.readTree(fixture("derivation.json"));
		ArrayNode formatting = ((ObjectNode) output.get("tests").get(0).get("assertions").get(0)).
			putArray("measurable_conditions");
		formatting.addObject().put("degree_word", "short").put("condition", "at most 3 sentences");
		formatting.addObject().put("degree_word", "polite").put("condition", "the reply holds no \"must\"");
		((ObjectNode) output.get("tests").get(1).get("assertions").get(0)).putArray("measurable_conditions").
			addObject().put("degree_word", "tidy").put("condition", "every item starts with `-`");
		SelectionPlan unselected = new SelectionPlan(List.of(), List.of(), List.of());

		String text = proposalSelecting(json.writeValueAsString(output), unselected).render();
		String without = proposalSelecting(unselected).render();

		requireThat(text, "text").contains("""
			## Evaluator selection

			The contract author wrote these measurable conditions in place of degree words:

			- `formatting` / `uses_requested_tone`: "short" becomes "at most 3 sentences"
			- `formatting` / `uses_requested_tone`: "polite" becomes "the reply holds no \\"must\\""
			- `plain_list` / `keeps_requested_tone`: "tidy" becomes "every item starts with `-`"
			""");
		requireThat(without, "without").doesNotContain("## Evaluator selection");
	}

	/**
	 * Verifies that the evaluator selection section warns, with the reason, for each assertion that the xhigh tier
	 * decides.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void selectionSectionWarnsForXhigh() throws InvalidProposalException
	{
		// Requirement: R-L28
		Contract contract = ContractFixtures.contract();
		RecordedSelection exhausted = SelectionFixtures.fellBack(contract, SelectionFixtures.ASSERTION_ID,
			"no_cheaper_tier_passed", Harness.CODEX);
		RecordedSelection failed = SelectionFixtures.fellBack(contract, SelectionFixtures.ASSERTION_ID,
			"assertion_certification_failed", Harness.CLAUDE);

		String text = proposalSelecting(new SelectionPlan(List.of(exhausted, failed), List.of(), List.of())).render();

		requireThat(text, "text").
			contains("`formatting` / `uses_requested_tone` on codex: WARNING: the xhigh tier decides this " +
				"assertion because no earlier tier agreed with every assertion tuning trial (no_cheaper_tier_passed)").
			contains("`formatting` / `uses_requested_tone` on claude: WARNING: the xhigh tier decides this " +
				"assertion because no earlier tier passed validation on the trials of assertion certification " +
				"(assertion_certification_failed)");
	}

	/**
	 * Verifies that the evaluator selection section says, for an assertion that the xhigh tier decides because the
	 * wording sensitivity check failed, that the check failed on a set of evaluator trials after the replacement sets
	 * were written.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void sectionWarnsWhenTrialsIgnoreWording() throws InvalidProposalException
	{
		// Requirement: R-L28
		Contract contract = ContractFixtures.contract();
		RecordedSelection failed = SelectionFixtures.fellBack(contract, SelectionFixtures.ASSERTION_ID,
			"trials_ignore_wording", Harness.CLAUDE);

		String text = proposalSelecting(new SelectionPlan(List.of(failed), List.of(), List.of())).render();

		requireThat(text, "text").
			contains("`formatting` / `uses_requested_tone` on claude: WARNING: the xhigh tier decides this " +
				"assertion because the wording sensitivity check failed on a set of evaluator trials after 2 " +
				"replacement sets (trials_ignore_wording)");
	}

	/**
	 * Verifies that the evaluator selection section says, for an assertion that the xhigh tier decides because the last
	 * validation attempt ended at the cap on faulty evaluator-trials, that the attempt ended at the cap.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void sectionWarnsForTooManyFaultyTrials() throws InvalidProposalException
	{
		// Requirement: R-L28
		Contract contract = ContractFixtures.contract();
		RecordedSelection capped = SelectionFixtures.capped(contract, SelectionFixtures.ASSERTION_ID);

		String text = proposalSelecting(new SelectionPlan(List.of(capped), List.of(), List.of())).render();

		requireThat(text, "text").
			contains("`formatting` / `uses_requested_tone` on claude: WARNING: the xhigh tier decides this " +
				"assertion because the last validation attempt ended at the cap of 10 faulty evaluator-trials " +
				"(too_many_faulty_trials)");
	}

	/**
	 * Verifies that the contract records the evaluator setting of each valid selection.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void contractRecordsValidSelections() throws InvalidProposalException
	{
		// Requirement: R-L28
		Contract contract = ContractFixtures.contract();
		RecordedSelection certified = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 0);
		RecordedSelection exhausted = SelectionFixtures.fellBack(contract, SelectionFixtures.ASSERTION_ID,
			"no_cheaper_tier_passed", Harness.CODEX);

		Proposal proposal = proposalSelecting(new SelectionPlan(List.of(certified, exhausted), List.of(), List.of()));

		requireThat(proposal.contract().evaluatorSetting(Harness.CLAUDE, SelectionFixtures.TEST_ID,
			SelectionFixtures.ASSERTION_ID).orElseThrow().resolution(), "claude").isEqualTo(SelectionFixtures.MEDIUM);
		requireThat(proposal.contract().evaluatorSetting(Harness.CODEX, SelectionFixtures.TEST_ID,
			SelectionFixtures.ASSERTION_ID).orElseThrow().reason(), "codexReason").isEqualTo("no_cheaper_tier_passed");
	}

	/**
	 * Verifies that a first-round disagreement count of any size changes no tier's result.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void firstRoundCountDecidesNothing() throws InvalidProposalException
	{
		// Requirement: R-L28
		Contract contract = ContractFixtures.contract();
		RecordedSelection none = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 0);
		RecordedSelection many = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 50);

		Proposal withNone = proposalSelecting(new SelectionPlan(List.of(none), List.of(), List.of()));
		Proposal withMany = proposalSelecting(new SelectionPlan(List.of(many), List.of(), List.of()));

		requireThat(withMany.contract().evaluatorSettings(), "settings").
			isEqualTo(withNone.contract().evaluatorSettings());
		requireThat(withMany.contract().evaluatorSettings(), "settings").isNotEmpty();
		requireThat(withNone.render(), "none").contains("first-round disagreements: 0 (decides nothing)");
		requireThat(withMany.render(), "many").contains("first-round disagreements: 50 (decides nothing)");
	}

	/**
	 * Verifies that the section lists each assertion that has no valid selection, with the reason and the consequence,
	 * and that the contract records no setting for it.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void selectionSectionListsPending() throws InvalidProposalException
	{
		// Requirement: R-L28
		// Requirement: R-L32
		Contract contract = ContractFixtures.contract();
		RecordedSelection stale = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 0);
		SelectionPlan.Pending pending = new SelectionPlan.Pending(Harness.CLAUDE, SelectionFixtures.TEST_ID,
			SelectionFixtures.ASSERTION_ID, "the certified agent assertion-evaluator-medium no longer resolves to " +
			"the model and effort that it was certified under");

		Proposal proposal = proposalSelecting(new SelectionPlan(List.of(), List.of(stale), List.of(pending)));

		requireThat(proposal.contract().evaluatorSettings(), "settings").isEmpty();
		requireThat(proposal.render(), "render").
			contains("`formatting` / `uses_requested_tone` on claude: no valid evaluator selection: the certified " +
				"agent assertion-evaluator-medium no longer resolves to the model and effort that it was " +
				"certified under. It is not evaluated until an evaluator selection for it is recorded; run `start` again " +
				"to select it").doesNotContain("The xhigh tier decides it");
	}

	/**
	 * Verifies that confirmation is refused while an evaluated assertion of a requested harness has no valid evaluator
	 * selection, that the refusal names the assertion and tells the user to run {@code start} again, and that the
	 * xhigh tier is not offered as the evaluator that decides it.
	 *
	 * @throws InvalidProposalException if the fixture is rejected
	 */
	@Test
	public void pendingSelectionRefusesConfirmation() throws InvalidProposalException
	{
		// Requirement: R-L25
		Contract contract = ContractFixtures.contract();
		RecordedSelection certified = SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 0);
		SelectionPlan.Pending pending = new SelectionPlan.Pending(Harness.CODEX, SelectionFixtures.TEST_ID,
			SelectionFixtures.ASSERTION_ID, "no evaluator selection has run for it");

		Proposal settled = proposalSelecting(new SelectionPlan(List.of(certified), List.of(), List.of()));
		Proposal waiting = proposalSelecting(new SelectionPlan(List.of(certified), List.of(), List.of(pending)));

		requireThat(settled.isConfirmable(PromptCertificationScope.WEAKEST_CELL), "settledConfirmable").isTrue();
		requireThat(waiting.isConfirmable(PromptCertificationScope.WEAKEST_CELL), "waitingConfirmable").isFalse();
		requireThat(waiting.confirmationRefusal(PromptCertificationScope.WEAKEST_CELL), "refusal").
			contains("`formatting` / `uses_requested_tone` on codex").contains("no evaluator selection has run for it").
			contains("Run `start` again").doesNotContain("xhigh");
	}

	/**
	 * Returns the proposal of the valid contract author output with an evaluator selection.
	 *
	 * @param selection the recorded selections and the assertions that have none
	 * @return the proposal
	 * @throws InvalidProposalException if the fixture is invalid
	 */
	private Proposal proposalSelecting(SelectionPlan selection) throws InvalidProposalException
	{
		return proposalSelecting(fixture("derivation.json"), selection);
	}

	/**
	 * Returns the proposal of a contract author output with an evaluator selection.
	 *
	 * @param output    the contract author output
	 * @param selection the recorded selections and the assertions that have none
	 * @return the proposal
	 * @throws InvalidProposalException if the output is invalid
	 */
	private Proposal proposalSelecting(String output, SelectionPlan selection) throws InvalidProposalException
	{
		DerivedProposal derived = contractAuthor.proposal(session(output), PROMPT_SYSTEM, PROFILES, Set.of(), SALT);
		return Proposal.of(derived, new Builder().build(), noLinks(), CONTROL_FILE,
			new FixedCalibrator(FixedCalibrator.STANDARD_CAP), schema, null, Map.of(), PluginCheck.NONE, List.of(),
			List.of(), HookReport.NONE, ReferencedFiles.NONE, BlockedEditReport.NONE, selection);
	}
}
