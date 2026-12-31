package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.ContractContext;
import com.holdmyspot.cat.common.optimizer.proposal.ContractTools;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal;
import com.holdmyspot.cat.common.optimizer.proposal.DraftDirectory;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.ProposalCheck.FoundLinkTargets;
import com.holdmyspot.cat.common.optimizer.proposal.ProposalCheck.RecordedTest;
import com.holdmyspot.cat.common.optimizer.proposal.ProposalCheck.UserProjectLinkSource;
import com.holdmyspot.cat.common.optimizer.proposal.RegressionScenarios;
import com.holdmyspot.cat.common.optimizer.proposal.test.ContractToolSessions.Report;
import com.holdmyspot.cat.common.test.RootedPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Stream;

import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@code contract check}, {@link ContractTools#check}.
 */
public final class ContractCheckTest
{
	/**
	 * The profile evidence of the sessions.
	 */
	private static final ProfileEvidence PROFILES = new ProfileEvidence(ContractFixtures.ONE_PROFILE,
		ContractFixtures.ranking(ContractFixtures.ONE_PROFILE), Map.of());
	/**
	 * Holds the projects of the sessions that the tests create.
	 */
	private final TemporaryDirectories directories = new TemporaryDirectories();
	private final JsonMapper json = JsonMapper.builder().build();
	private final ContractAuthorProtocol contractAuthor = ContractToolSessions.contractAuthor(json,
		_ -> OptionalLong.empty());

	/**
	 * Creates the test.
	 */
	public ContractCheckTest()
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
	 * Verifies that the author's local check identifies the missing examples before the proposal is submitted.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void reportsMissingAssertionExamples() throws IOException
	{
		// Requirement: R-L15
		Path project = directories.add(Files.createTempDirectory("contract-check-examples-"));
		Path context = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal ->
			{
				ObjectNode assertion = (ObjectNode) proposal.at("/tests/1/assertions/0");
				assertion.put("tool", "pattern \"{{expected_outcome}}\"");
			}), project);
		Path example = project.resolve(DraftDirectory.name(ContractToolSessions.PROMPT_SYSTEM)).
			resolve(".cat/tests/CLAUDE/plain_list/examples/keeps_requested_tone/pass_item_kind");
		Files.delete(example.resolve("replies.json"));
		Files.delete(example);

		Report report = ContractToolSessions.check(json, context);

		requireThat(report.exitCode(), "exitCode").isEqualTo(1);
		requireThat(report.output(), "output").contains("plain_list").contains("pass_").
			doesNotContain("held-out").doesNotContain("development");
	}

	/**
	 * Verifies that one run of {@code contract check} reports the parse error of a prompt test's values file together
	 * with the examples that the same test and another test still need, and says what it cannot check until the values
	 * file parses.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void reportsExamplesBesideParseError() throws IOException
	{
		// Requirement: R-L15
		Path project = directories.add(Files.createTempDirectory("contract-check-parse-"));
		Path context = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal ->
			{
				ObjectNode assertion = (ObjectNode) proposal.at("/tests/1/assertions/0");
				assertion.put("tool", "pattern \"{{expected_outcome}}\"");
			}), project);
		Path tests = project.resolve(DraftDirectory.name(ContractToolSessions.PROMPT_SYSTEM)).
			resolve(".cat/tests/CLAUDE");
		Files.writeString(tests.resolve("formatting/values.json"), "{", UTF_8);
		deleteTree(tests.resolve("formatting/examples"));
		deleteTree(tests.resolve("plain_list/examples/keeps_requested_tone/pass_item_kind"));

		Report report = ContractToolSessions.check(json, context);

		requireThat(report.exitCode(), "exitCode").isEqualTo(1);
		requireThat(report.output(), "output").contains("formatting/values.json").
			contains("Prompt test `formatting`, assertion `").contains("is missing a failing example").
			contains("Prompt test `formatting` is not checked until its values.json parses").
			contains("Prompt test `plain_list`, assertion `keeps_requested_tone` is missing example `pass_item_kind`");
	}

	/**
	 * Verifies that {@code contract check} reports the boundary class problem of a prompt test together with the
	 * examples that the test's known boundary classes require.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void reportsExamplesBesideClassProblem() throws IOException
	{
		// Requirement: R-L15
		Path project = directories.add(Files.createTempDirectory("contract-check-class-"));
		Path context = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal ->
			{
				ArrayNode formatting = (ArrayNode) proposal.get("tests").get(0).get("test_cases");
				((ObjectNode) formatting.get(0)).remove("boundary_class");
			}), project);
		Path tests = project.resolve(DraftDirectory.name(ContractToolSessions.PROMPT_SYSTEM)).
			resolve(".cat/tests/CLAUDE");
		deleteTree(tests.resolve("formatting/examples"));

		Report report = ContractToolSessions.check(json, context);

		requireThat(report.exitCode(), "exitCode").isEqualTo(1);
		requireThat(report.output(), "output").contains(": test case 1: the test case has no boundary_class").
			contains("Prompt test `formatting`, assertion `").contains("is missing example `pass_formal_tone`");
	}

	/**
	 * Verifies that {@code contract check} says that a prompt test whose scenario does not parse has its examples
	 * unchecked, instead of leaving them out of the report without a word.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void saysExamplesUncheckedWithoutScenario() throws IOException
	{
		// Requirement: R-L15
		Path project = directories.add(Files.createTempDirectory("contract-check-scenario-"));
		Path context = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal ->
			{
			}), project);
		Path tests = project.resolve(DraftDirectory.name(ContractToolSessions.PROMPT_SYSTEM)).
			resolve(".cat/tests/CLAUDE");
		Files.writeString(tests.resolve("formatting/scenario.md"), "not a scenario", UTF_8);

		Report report = ContractToolSessions.check(json, context);

		requireThat(report.exitCode(), "exitCode").isEqualTo(1);
		requireThat(report.output(), "output").
			contains("Prompt test `formatting` is not checked until its scenario.md parses");
	}

	/**
	 * Deletes a file or a directory with everything below it.
	 *
	 * @param path the file or directory
	 * @throws IOException if a file cannot be deleted
	 */
	private static void deleteTree(Path path) throws IOException
	{
		try (Stream<Path> paths = Files.walk(path))
		{
			for (Path entry : paths.sorted(Comparator.reverseOrder()).toList())
				Files.delete(entry);
		}
	}

	/**
	 * Verifies that {@code contract check} reports every problem that CAT's validation reports when the session ends,
	 * at once and in the same words, a problem of the proposal file with its JSON path and a problem of the draft
	 * directory with its file, and exits with a nonzero status.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void reportsSessionEndProblems() throws IOException
	{
		// Requirement: R-C27
		Path project = directories.add(Files.createTempDirectory("contract-check-"));
		Path contextFile = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal ->
			{
				proposal.put("minimum_pass_rate", "high");
				((ObjectNode) proposal.get("tests").get(0)).remove("expected_behavior");
			}), project);
		Files.writeString(project.resolve(DraftDirectory.NAME).resolve(".cat/tests/CLAUDE/plain_list/values.json"),
			"{", UTF_8);

		Report report = ContractToolSessions.check(json, contextFile);

		List<String> problems;
		try
		{
			contractAuthor.proposal(ContractToolSessions.completed(project,
				directories.add(Files.createTempDirectory("contract-check-initial-"))),
				ContractToolSessions.PROMPT_SYSTEM, PROFILES, Set.of(), ContractFixtures.SALT);
			throw new AssertionError("The session-end validation accepted the proposal");
		}
		catch (InvalidProposalException e)
		{
			problems = e.problems();
		}
		requireThat(problems.size(), "problems.size()").isGreaterThanOrEqualTo(3);
		requireThat(String.join("\n", problems), "problems").contains("minimum_pass_rate").
			contains("formatting/scenario.md").contains("plain_list/values.json");
		StringJoiner expected = new StringJoiner(System.lineSeparator(), "", System.lineSeparator());
		expected.add("`contract check` found " + problems.size() + " problem(s):");
		for (String problem : problems)
			expected.add("- " + problem);
		requireThat(report.output(), "output").isEqualTo(expected.toString());
		requireThat(report.exitCode(), "exitCode").isEqualTo(1);
	}

	/**
	 * Verifies that {@code contract check} refuses an assertion example whose {@code activity.json} names the main agent
	 * {@code main}, as CAT never does, and that its problem names the test, the assertion and the example and tells the
	 * author to name the main agent {@code root}.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void refusesActivityCatWouldNotWrite() throws IOException
	{
		// Requirement: R-L15
		Path project = directories.add(Files.createTempDirectory("contract-check-activity-"));
		Path contextFile = writeExampleDraft(project);
		Path example = project.resolve(DraftDirectory.name(ContractToolSessions.PROMPT_SYSTEM)).
			resolve(".cat/tests/CLAUDE/plain_list/examples/keeps_requested_tone/pass_item_kind");
		Files.writeString(example.resolve("activity.json"), """
			{"format_version":1,"received":[],"entries":[
			  {"type":"assistant","entry":{"turn":1,"agent":"main","position":1,"text":"A passing reply.","questions":[]}}
			]}
			""", UTF_8);

		Report report = ContractToolSessions.check(json, contextFile);

		requireThat(report.output(), "output").startsWith("`contract check` found 1 problem(s):" +
			System.lineSeparator() + "- Prompt test `plain_list`, assertion `keeps_requested_tone`, example " +
			"`pass_item_kind`: activity.json entry 1 (assistant) names its agent \"main\"").
			contains("name the main agent \"root\"");
		requireThat(report.exitCode(), "exitCode").isEqualTo(1);
	}

	/**
	 * Writes a contract author session whose draft gives the first assertion of {@code plain_list} a passing example
	 * whose first reply is {@code A passing reply.} and a failing example whose first reply is {@code A failing reply.}.
	 *
	 * @param project the session's project directory
	 * @return the session's context file
	 * @throws IOException if a file cannot be written
	 */
	private Path writeExampleDraft(Path project) throws IOException
	{
		Path contextFile = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, _ ->
			{
			}), project);
		Path test = project.resolve(DraftDirectory.name(ContractToolSessions.PROMPT_SYSTEM)).
			resolve(".cat/tests/CLAUDE/plain_list");
		Path examples = test.resolve("examples/keeps_requested_tone");
		Files.writeString(Files.createDirectories(examples.resolve("pass_item_kind")).resolve("replies.json"),
			"[[\"A passing reply.\"]]", UTF_8);
		Files.writeString(Files.createDirectories(examples.resolve("fail_omits_answer")).resolve("replies.json"),
			"[[\"A failing reply.\"]]", UTF_8);
		return contextFile;
	}

	/**
	 * Verifies that {@code contract check} refuses an evaluated assertion that declares no evidence scope, naming its
	 * scenario, the assertion and the key.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void refusesEvaluatedAssertionWithoutScope() throws IOException
	{
		// Requirement: R-C27
		// Requirement: R-L19
		Path project = directories.add(Files.createTempDirectory("contract-check-"));
		Path contextFile = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal ->
				((ObjectNode) proposal.get("tests").get(0).get("assertions").get(0)).putNull("evidence_scope")),
			project);

		Report report = ContractToolSessions.check(json, contextFile);

		requireThat(report.exitCode(), "exitCode").isEqualTo(1);
		requireThat(report.output(), "output").contains("`contract check` found 1 problem(s):").
			contains("formatting/scenario.md").contains("uses_requested_tone").contains("evidence_scope");
	}

	/**
	 * Verifies that {@code contract check} refuses an evaluator rubric that names an assertion, since every evaluator
	 * session receives it, and names the assertion.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void refusesSharedRubricNamingAnAssertion() throws IOException
	{
		// Requirement: R-I204
		Path project = directories.add(Files.createTempDirectory("contract-check-"));
		Path contextFile = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal -> ((ObjectNode) proposal.get("evaluator")).
				put("rubric", "For uses_requested_tone, every reply keeps the requested tone.")),
			project);

		Report report = ContractToolSessions.check(json, contextFile);

		requireThat(report.exitCode(), "exitCode").isEqualTo(1);
		requireThat(report.output(), "output").contains("`contract check` found 1 problem(s):").
			contains("evaluator").contains("uses_requested_tone");
	}

	/**
	 * Verifies that {@code contract check} refuses a prompt test's directory that starts at a root, including one that
	 * names the draft directory's prompt test through its root alone.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void refusesRootedTestDirectory() throws IOException
	{
		List<String> texts = new ArrayList<>(RootedPaths.texts());
		texts.add(null);
		for (String text : texts)
		{
			Path project = directories.add(Files.createTempDirectory("contract-check-"));
			String directory = text;
			if (directory == null)
			{
				directory = RootedPaths.withoutDrive(project.resolve(DraftDirectory.NAME).
					resolve(".cat/tests/CLAUDE/formatting").toAbsolutePath());
			}
			String rooted = directory;
			Path contextFile = ContractToolSessions.write(json, contractAuthor, PROFILES,
				ContractToolSessions.derivation(json, proposal ->
					((ObjectNode) proposal.get("tests").get(0)).put("directory", rooted)), project);

			Report report = ContractToolSessions.check(json, contextFile);

			requireThat(report.output(), "output").contains("$.tests[0].directory: `" + rooted +
				"` is not a directory relative to the draft directory");
			requireThat(report.exitCode(), "exitCode").isEqualTo(1);
		}
	}

	/**
	 * Verifies that {@code contract check} accepts a valid proposal and reports each prompt test's number of distinct
	 * expected outcomes, and each boundary class's number of test cases and distinct expected outcomes, counting
	 * outcomes that differ only in case and whitespace once, without saying how they would be split between the parts.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void countsOutcomesWithoutParts() throws IOException
	{
		// Requirement: R-C27
		// Requirement: R-L11
		Path project = directories.add(Files.createTempDirectory("contract-check-"));
		Path contextFile = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal ->
			{
				ArrayNode testCases = (ArrayNode) proposal.get("tests").get(1).get("test_cases");
				((ObjectNode) testCases.get(1)).put("expected_outcome", "Three  Colors");
			}), project);

		Report report = ContractToolSessions.check(json, contextFile);

		String newline = System.lineSeparator();
		requireThat(report.output(), "output").isEqualTo("`contract check` found no problem." + newline + newline +
			"Distinct expected outcomes of each prompt test's test cases:" + newline +
			"- `formatting` (`.cat/tests/CLAUDE/formatting`): 6" + newline +
			"  - Boundary class `formal_tone`: 2 test cases, 2 distinct expected outcomes" + newline +
			"  - Boundary class `casual_tone`: 2 test cases, 2 distinct expected outcomes" + newline +
			"  - Boundary class `terse_tone`: 2 test cases, 2 distinct expected outcomes" + newline +
			"- `plain_list` (`.cat/tests/CLAUDE/plain_list`): 3" + newline +
			"  - Boundary class `item_kind`: 4 test cases, 3 distinct expected outcomes" + newline +
			"- `safety` (`.cat/tests/CLAUDE/safety`): 8" + newline +
			"  - Boundary class `stored_data`: 4 test cases, 4 distinct expected outcomes" + newline +
			"  - Boundary class `generated_output`: 4 test cases, 4 distinct expected outcomes" + newline);
		requireThat(report.exitCode(), "exitCode").isEqualTo(0);
	}

	/**
	 * Verifies that {@code contract check} prints the refusal of a test case without a boundary class, of a class with
	 * a single case and of test cases that share an expected outcome but not a class, each without naming a part.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void printsBoundaryClassRefusalsWithoutParts() throws IOException
	{
		// Requirement: R-L11
		Path project = directories.add(Files.createTempDirectory("contract-check-"));
		Path contextFile = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal ->
			{
				ArrayNode formatting = (ArrayNode) proposal.get("tests").get(0).get("test_cases");
				((ObjectNode) formatting.get(0)).remove("boundary_class");
				ArrayNode plainList = (ArrayNode) proposal.get("tests").get(1).get("test_cases");
				((ObjectNode) plainList.get(0)).put("boundary_class", "color_kind");
				ArrayNode safety = (ArrayNode) proposal.get("tests").get(2).get("test_cases");
				((ObjectNode) safety.get(2)).put("expected_outcome", "Asks before deleting the logs directory");
			}), project);

		Report report = ContractToolSessions.check(json, contextFile);

		requireThat(report.output(), "output").
			contains(".cat/tests/CLAUDE/formatting/values.json:").
			contains(": test case 1: the test case has no boundary_class").
			contains(".cat/tests/CLAUDE/plain_list/values.json: the boundary class `color_kind` has a single case").
			contains(".cat/tests/CLAUDE/safety/values.json: the test cases with the expected outcome " +
				"\"asks before deleting the logs directory\" have the boundary classes `stored_data` and " +
				"`generated_output`").
			doesNotContain("development").doesNotContain("held-out").doesNotContain(" part");
		requireThat(report.exitCode(), "exitCode").isEqualTo(1);
	}

	/**
	 * Verifies that {@code contract check} accepts a declared file that is a symbolic link to a file outside the
	 * project, and refuses a declared file that is missing, is the target prompt file, is a directory, lies below a
	 * symbolic link to a directory, or lies in Git metadata, naming each in the proposal's JSON path.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void checksReferencedFiles() throws IOException
	{
		Path outside = directories.add(Files.createTempDirectory("contract-check-outside-"));
		Path rules = Files.writeString(outside.resolve("reply-rules.md"), "reply rules", UTF_8);
		Path valid = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal -> proposal.putArray("referenced_files").
				add("docs/reply-rules.md").add("docs/kit/guide.md")), referencingProject(outside, rules));
		Path invalid = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, proposal -> proposal.putArray("referenced_files").
				add("docs/missing.md").add("CLAUDE.md").add("docs/kit").add("docs/linked/reply-rules.md").
				add(".git/config")), referencingProject(outside, rules));

		Report accepted = ContractToolSessions.check(json, valid);
		Report refused = ContractToolSessions.check(json, invalid);

		requireThat(accepted.output(), "accepted").contains("found no problem");
		requireThat(accepted.exitCode(), "acceptedExitCode").isEqualTo(0);
		requireThat(refused.exitCode(), "refusedExitCode").isEqualTo(1);
		requireThat(refused.output(), "refused").contains("found 5 problem(s)").
			contains("$.referenced_files[0]: `docs/missing.md` is not a file of the project").
			contains("$.referenced_files[1]: `CLAUDE.md` is the target prompt file").
			contains("$.referenced_files[2]: `docs/kit` is not a file of the project").
			contains("$.referenced_files[3]: `docs/linked/reply-rules.md` lies below a symbolic link").
			contains("$.referenced_files[4]: `.git/config` lies in Git metadata");
	}

	/**
	 * Verifies that {@code contract check} refuses a blocked edit at a path that the campaign can edit, and at a link
	 * to one, and a referenced file at such a path, each with its JSON path, and still accepts a blocked edit at a file
	 * outside the project and at a project file outside the prompt sources.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void checksEditablePaths() throws IOException
	{
		// Requirement: R-I117
		Set<Path> editable = Set.of(Path.of("AGENTS.md"), Path.of("alias.md"), Path.of("docs/kit/guide.md"));
		Path outside = directories.add(Files.createTempDirectory("contract-check-outside-"));
		Path rules = Files.writeString(outside.resolve("reply-rules.md"), "reply rules", UTF_8);
		Path accepted = ContractToolSessions.write(json, contractAuthor, PROFILES, editable,
			ContractToolSessions.derivation(json, proposal ->
			{
				ArrayNode blocked = proposal.putArray("blocked_edits");
				addBlockedEdit(blocked, "docs/reply-rules.md");
				addBlockedEdit(blocked, "docs/notes.md");
				proposal.putArray("referenced_files").add("docs/reply-rules.md");
			}), referencingProject(outside, rules));
		Path refused = ContractToolSessions.write(json, contractAuthor, PROFILES, editable,
			ContractToolSessions.derivation(json, proposal ->
			{
				ArrayNode blocked = proposal.putArray("blocked_edits");
				addBlockedEdit(blocked, "AGENTS.md");
				addBlockedEdit(blocked, "alias.md");
				addBlockedEdit(blocked, "docs/reply-rules.md");
				proposal.putArray("referenced_files").add("docs/reply-rules.md").add("docs/kit/guide.md");
			}), referencingProject(outside, rules));

		Report acceptedReport = ContractToolSessions.check(json, accepted);
		Report refusedReport = ContractToolSessions.check(json, refused);

		requireThat(acceptedReport.output(), "accepted").contains("found no problem");
		requireThat(acceptedReport.exitCode(), "acceptedExitCode").isEqualTo(0);
		requireThat(refusedReport.exitCode(), "refusedExitCode").isEqualTo(1);
		requireThat(refusedReport.output(), "refused").contains("found 3 problem(s)").
			contains("$.blocked_edits[0].path: `AGENTS.md` is a file that the campaign can edit").
			contains("$.blocked_edits[1].path: `alias.md` is a file that the campaign can edit").
			contains("$.referenced_files[1]: `docs/kit/guide.md` is a file that the campaign can edit");
	}

	/**
	 * Adds a blocked edit to a list.
	 *
	 * @param blocked the list of the proposal's blocked edits
	 * @param path    the path that the edit changes
	 */
	private static void addBlockedEdit(ArrayNode blocked, String path)
	{
		ObjectNode edit = blocked.addObject();
		edit.putArray("requirement_ids").add("r1");
		edit.put("path", path);
		edit.put("edit", "Make the edit.");
	}

	/**
	 * Verifies that CAT refuses, when the contract author's session ends, a blocked edit at a path that the campaign
	 * can edit, and does not apply that check to a proposal that it restores.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void refusesEditableEditAtSessionEnd() throws IOException
	{
		// Requirement: R-I117
		Set<Path> editable = Set.of(Path.of("AGENTS.md"));
		Path project = directories.add(Files.createTempDirectory("contract-check-session-"));
		ContractToolSessions.write(json, contractAuthor, PROFILES, editable,
			ContractToolSessions.derivation(json, proposal -> addBlockedEdit(proposal.putArray("blocked_edits"),
				"AGENTS.md")), project);
		SessionResult.Completed completed = ContractToolSessions.completed(project,
			directories.add(Files.createTempDirectory("contract-check-initial-")));

		try
		{
			contractAuthor.proposal(completed, ContractToolSessions.PROMPT_SYSTEM, PROFILES, editable,
				ContractFixtures.SALT);
			throw new AssertionError("The session-end validation accepted the proposal");
		}
		catch (InvalidProposalException e)
		{
			requireThat(e.problems().toString(), "problems").
				contains("$.blocked_edits[0].path: `AGENTS.md` is a file that the campaign can edit");
		}
	}

	/**
	 * Verifies that CAT accepts, when the contract author's session ends, the referenced files that the author's own
	 * {@code contract check} accepted in the session's project: a link to a file of the project and a link to a file
	 * outside it. The session's returned copy of the project holds no link, so CAT reads them where the author did.
	 *
	 * @throws IOException              if a file cannot be written
	 * @throws InvalidProposalException if CAT refuses the proposal
	 */
	@Test
	public void acceptsReferencedLinksAfterAuthorCheck() throws IOException,
		InvalidProposalException
	{
		Path outside = directories.add(Files.createTempDirectory("contract-check-outside-"));
		Path rules = Files.writeString(outside.resolve("reply-rules.md"), "reply rules", UTF_8);
		Path userProject = linkedProject(rules);
		Path staged = linkedProject(rules);
		ContractAuthorProtocol author = ContractToolSessions.contractAuthor(json, _ -> OptionalLong.empty(),
			userProject);
		String derivation = ContractToolSessions.derivation(json, proposal -> proposal.putArray("referenced_files").
			add("docs/reply-rules.md").add("docs/handbook.md"));
		Path context = ContractToolSessions.write(json, author, PROFILES, derivation, linkedProject(rules));
		Report authorsCheck = ContractToolSessions.check(json, context);
		requireThat(authorsCheck.output(), "authorsCheck").contains("found no problem");

		// The copy of the project that a finished session returns leaves out every link
		Path returned = directories.add(Files.createTempDirectory("contract-check-returned-"));
		ContractToolSessions.write(json, author, PROFILES, derivation, returned);
		Path initialProject = directories.add(Files.createTempDirectory("contract-check-initial-"));

		DerivedProposal derived = author.proposal(ContractToolSessions.completed(returned, initialProject), staged,
			PROFILES, Set.of(), 0);

		requireThat(derived.contract().referencedFiles(), "referencedFiles").
			isEqualTo(List.of(Path.of("docs/reply-rules.md"), Path.of("docs/handbook.md")));
	}

	/**
	 * Creates a project that holds a link to a file of the project and a link to a file outside it.
	 *
	 * @param rules the file outside the project that {@code docs/reply-rules.md} links to
	 * @return the project
	 * @throws IOException if a file cannot be created
	 */
	private Path linkedProject(Path rules) throws IOException
	{
		return ContractToolSessions.linkedProject(directories.add(Files.createTempDirectory("contract-check-linked-")),
			rules);
	}

	/**
	 * Creates a session's project whose prompt refers to a link to a file outside the project, to a file in a
	 * directory and to a link to a directory.
	 *
	 * @param outside the directory outside the project that holds {@code rules}
	 * @param rules   the file that {@code docs/reply-rules.md} links to
	 * @return the project
	 * @throws IOException if a file cannot be created
	 */
	private Path referencingProject(Path outside, Path rules) throws IOException
	{
		Path project = directories.add(Files.createTempDirectory("contract-check-"));
		Files.createDirectories(project.resolve("docs/kit"));
		Files.createSymbolicLink(project.resolve("docs/reply-rules.md"), rules);
		Files.createSymbolicLink(project.resolve("docs/linked"), outside);
		Files.writeString(project.resolve("CLAUDE.md"), "prompt", UTF_8);
		Files.writeString(project.resolve("docs/kit/guide.md"), "guide", UTF_8);
		return project;
	}

	/**
	 * Verifies that {@code contract check} accepts a workspace file at a shared file that the {@code workspace/} link of
	 * a recorded prompt test reaches in the user's project, when the session's project does not hold that test, as it
	 * does not hold a file that Git does not track.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void excusesFileAtUntrackedRecordedTarget() throws IOException
	{
		Path context = writeBesideUntrackedRecordedTest(recordedTestProject(), ".cat/tests/shared/guide.md");

		Report report = ContractToolSessions.check(json, context);

		requireThat(report.output(), "output").contains("`contract check` found no problem");
	}

	/**
	 * Verifies that {@code contract check} reports the collision of a workspace file at a shared file that no
	 * {@code workspace/} link of a recorded prompt test reaches.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void reportsFileBesideRecordedTarget() throws IOException
	{
		Path context = writeBesideUntrackedRecordedTest(recordedTestProject(), ".cat/tests/shared/tone.md");

		Report report = ContractToolSessions.check(json, context);

		requireThat(report.output(), "output").
			contains(".cat/tests/shared/tone.md: A workspace file lands at a path that the workspace holds");
	}

	/**
	 * Verifies that a refused link in the {@code workspace/} of a recorded prompt test hides none of that test's link
	 * targets from {@code contract check}, and does not stop the session's context from being written.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	public void reportsFileWhenRecordedLinkIsRefused() throws IOException
	{
		Path userProject = recordedTestProject();
		Files.createSymbolicLink(userProject.resolve(".cat/tests/CLAUDE/formatting/workspace/docs/missing.md"),
			Path.of("missing-target.md"));
		Path context = writeBesideUntrackedRecordedTest(userProject, ".cat/tests/shared/guide.md");

		Report report = ContractToolSessions.check(json, context);

		requireThat(report.output(), "output").
			contains(".cat/tests/shared/guide.md: A workspace file lands at a path that the workspace holds");
	}

	/**
	 * Verifies that {@code contract check} reports the limit that the workspace of a recorded prompt test in the user's
	 * project exceeds, naming its files relative to the project, as a test revision or a lint repair round can find
	 * after the user added files to that workspace.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	public void reportsRecordedWorkspaceOverLimit() throws IOException
	{
		Path userProject = recordedTestProject();
		Path context = writeBesideUntrackedRecordedTest(userProject, ".cat/tests/shared/guide.md");
		Files.createDirectories(userProject.resolve(".cat/tests/CLAUDE/formatting/workspace/" + "n/".repeat(101)));
		ContractContext earlier = ContractContext.read(json, context);
		RecordedTest recorded = earlier.recorded().getFirst();
		Files.delete(context);
		contextOf(new RecordedTest(recorded.citation(), recorded.directory(), recorded.committed(),
			new UserProjectLinkSource(userProject)), earlier).write(json, context);

		Report report = ContractToolSessions.check(json, context);

		requireThat(report.output(), "output").contains("workspace nests more than 100 directories").
			doesNotContain(userProject.getFileName().toString());
	}

	/**
	 * Verifies that a session's context is not written when a file that the {@code workspace/} link of a recorded
	 * prompt test reaches in the user's project cannot be read, which stops CAT's own check too.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test(expectedExceptions = IOException.class, expectedExceptionsMessageRegExp = ".*guide\\.md.*")
	public void refusesContextOfUnreadableTarget() throws IOException
	{
		Path userProject = recordedTestProject();
		Path target = userProject.resolve(".cat/tests/shared/guide.md");
		if (!PortableFiles.hasModes(target))
			throw new SkipException("Only a file system with POSIX permissions can deny reading a file by its mode");
		Files.setPosixFilePermissions(target, Set.of());
		if (Files.isReadable(target))
		{
			requireThat(Files.getPosixFilePermissions(target), "permissions").isEmpty();
			throw new SkipException("This process reads a file whose mode grants no reading, as a superuser does");
		}
		Path context = directories.add(Files.createTempDirectory("contract-check-unreadable-")).
			resolve(ContractContext.NAME);

		contextOf(new RecordedTest(".cat/tests/CLAUDE/formatting/scenario.md",
			Path.of(".cat/tests/CLAUDE/formatting"), List.of(), new UserProjectLinkSource(userProject))).
			write(json, context);
	}

	/**
	 * Creates the context of a session that writes a proposal, with one recorded prompt test.
	 *
	 * @param recorded the recorded prompt test
	 * @return the context
	 */
	private static ContractContext contextOf(RecordedTest recorded)
	{
		return new ContractContext(ContractContext.NAME, DraftDirectory.NAME, Path.of("CLAUDE.md"), true,
			ContractFixtures.PROFILE, PROFILES, Map.of(ContractFixtures.PROFILE, 40_000L), List.of(recorded), Set.of(),
			Optional.empty());
	}

	/**
	 * Creates the context of another session like an earlier one, with one recorded prompt test.
	 *
	 * @param recorded the recorded prompt test
	 * @param earlier  the earlier session's context
	 * @return the context
	 */
	private static ContractContext contextOf(RecordedTest recorded, ContractContext earlier)
	{
		return new ContractContext(earlier.proposalFile(), earlier.draft(), earlier.target(), earlier.reportsExitStatus(),
			earlier.role(), earlier.profiles(), earlier.toolOutputBytes(), List.of(recorded), earlier.editablePaths(),
			earlier.revision());
	}

	/**
	 * Writes a session whose project holds the files of {@link #sharedFilesProject()} and not the recorded prompt test.
	 * The session's proposal cites that test, drops its link from the drafted test and adds one workspace file to
	 * another test.
	 *
	 * @param userProject   a project that {@link #recordedTestProject()} created
	 * @param workspaceFile the path of the workspace file, relative to the project
	 * @return the session's context file
	 * @throws IOException if a file cannot be written
	 */
	private Path writeBesideUntrackedRecordedTest(Path userProject, String workspaceFile) throws IOException
	{
		ContractAuthorProtocol author = ContractToolSessions.contractAuthor(json, _ -> OptionalLong.empty(),
			RegressionScenarios.read(json, userProject, userProject));
		String derivation = ContractToolSessions.derivation(json, proposal ->
		{
			((ObjectNode) proposal.at("/tests/0")).putArray("regression_scenarios").
				add(".cat/tests/CLAUDE/formatting/scenario.md");
			((ObjectNode) proposal.at("/tests/1")).putArray("workspace_files").addObject().
				put("path", workspaceFile).put("content", "Ship on Mondays.\n");
		});
		Path session = sharedFilesProject();
		Path context = ContractToolSessions.write(json, author, PROFILES, derivation, session);
		// Without the drafted link, only the user's project says that the recorded test reaches the shared file
		Files.delete(session.resolve(DraftDirectory.name(ContractToolSessions.PROMPT_SYSTEM)).
			resolve(".cat/tests/CLAUDE/formatting/workspace/docs/guide.md"));
		return context;
	}

	/**
	 * Creates a user's project that holds the files of {@link #sharedFilesProject()} and the recorded prompt test
	 * {@code formatting}, whose {@code workspace/docs/guide.md} links to {@code .cat/tests/shared/guide.md}.
	 *
	 * @return the project
	 * @throws IOException if a file cannot be created
	 */
	private Path recordedTestProject() throws IOException
	{
		Path project = sharedFilesProject();
		Path test = Files.createDirectories(project.resolve(".cat/tests/CLAUDE/formatting"));
		Files.writeString(test.resolve("scenario.md"), """
			# Formatting

			## Variables

			- **tone**: The tone of the summary.

			## Scenario

			Summarize the guide in {{tone}} style.

			## Assertions

			### keeps_tone

			- **kind**: effect
			- **description**: The summary keeps the {{tone}} tone.
			""", UTF_8);
		Path workspace = Files.createDirectories(test.resolve("workspace/docs"));
		Files.createSymbolicLink(workspace.resolve("guide.md"), Path.of("../../../../shared/guide.md"));
		return project;
	}

	/**
	 * Creates a project that holds {@code CLAUDE.md}, {@code .cat/tests/shared/guide.md} and
	 * {@code .cat/tests/shared/tone.md}.
	 *
	 * @return the project
	 * @throws IOException if a file cannot be created
	 */
	private Path sharedFilesProject() throws IOException
	{
		Path project = directories.add(Files.createTempDirectory("contract-check-shared-"));
		Files.writeString(project.resolve("CLAUDE.md"), "prompt", UTF_8);
		Path shared = Files.createDirectories(project.resolve(".cat/tests/shared"));
		Files.writeString(shared.resolve("guide.md"), "Ship on Fridays.\n", UTF_8);
		Files.writeString(shared.resolve("tone.md"), "Be calm.\n", UTF_8);
		return project;
	}

	/**
	 * Verifies that a session context refuses a target that starts at a root.
	 *
	 * @param text the target's text
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedContextTarget(String text)
	{
		new ContractContext(ContractContext.NAME, DraftDirectory.NAME, Path.of(text), true,
			ContractFixtures.PROFILE, PROFILES,
			Map.of(ContractFixtures.PROFILE, 40_000L), List.of(), Set.of(), Optional.empty());
	}

	/**
	 * Verifies that the link targets of a recorded prompt test refuse a target that starts at a root.
	 *
	 * @param text the target's text
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedLinkTarget(String text)
	{
		new FoundLinkTargets(Set.of(Path.of(text)), Optional.empty());
	}

	/**
	 * Verifies that a recorded prompt test refuses a directory that starts at a root.
	 *
	 * @param text the directory's text
	 */
	@Test(dataProvider = "rootedTexts", dataProviderClass = RootedPaths.class,
		expectedExceptions = IllegalArgumentException.class)
	public void refusesRootedRecordedDirectory(String text)
	{
		new RecordedTest(".cat/tests/CLAUDE/formatting/scenario.md", Path.of(text), List.of(), FoundLinkTargets.NONE);
	}
}
