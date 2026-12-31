package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestValueJson;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.TrialCheckFailure;
import com.holdmyspot.cat.common.optimizer.proposal.ProposalCheck.FoundLinkTargets;
import com.holdmyspot.cat.common.optimizer.proposal.ProposalCheck.RecordedTest;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the contract tools need to validate a contract author's proposal file and draft directory inside the contract
 * author's session, without reading the campaign's held-out directory. CAT writes it into the session's project
 * beside the proposal file.
 * <p>
 * It holds no salt: the tools validate with a salt of {@code 0}, so that they never reveal which expected outcomes the
 * proposal's salt assigns to the held-out part.
 *
 * @param proposalFile      the name of the proposal file, or of a test revision's result file, relative to the project
 * @param draft             the name of the draft directory, relative to the project
 * @param target            the campaign's target, relative to the project
 * @param reportsExitStatus {@code true} if the harness reports the exit status of commands
 * @param role              the profile of the harness's role sessions, which the evaluator runs with
 * @param profiles          the profile inventory, its capability ranking and the bindings that CAT read
 * @param toolOutputBytes   the number of bytes of each tool output that a trial receives whole, for each profile of
 *                          the inventory whose limit the harness states
 * @param recorded          the recorded prompt tests of the target
 * @param editablePaths     the paths, relative to the project, that the campaign can edit, which no blocked edit or
 *                          referenced file of a proposal may name; empty for a session that does not write a proposal
 * @param revision          the confirmed contract whose prompt tests a test revision session or a lint repair round
 *                          examines, or empty for a session that writes a proposal
 */
public record ContractContext(String proposalFile, String draft, Path target, boolean reportsExitStatus,
	TrialProfile role, ProfileEvidence profiles, Map<TrialProfile, Long> toolOutputBytes, List<RecordedTest> recorded,
	Set<Path> editablePaths, Optional<Revision> revision)
{
	/**
	 * The name of the file when the session's project does not already hold a file by that name.
	 */
	public static final String NAME = "cat-contract.json";
	/**
	 * The start of the file's name when the project already holds {@link #NAME}.
	 */
	private static final String STEM = "cat-contract-";
	/**
	 * The version of the file's layout.
	 */
	private static final int FORMAT_VERSION = 3;

	/**
	 * Creates a context.
	 *
	 * @param proposalFile      the name of the proposal file, relative to the project
	 * @param draft             the name of the draft directory, relative to the project
	 * @param target            the campaign's target, relative to the project
	 * @param reportsExitStatus {@code true} if the harness reports the exit status of commands
	 * @param role              the profile of the harness's role sessions, which the evaluator runs with
	 * @param profiles          the profile inventory, its capability ranking and the bindings that CAT read
	 * @param toolOutputBytes   the number of bytes of each tool output that a trial receives whole, for each profile
	 *                          of the inventory whose limit the harness states
	 * @param recorded          the recorded prompt tests of the target
	 * @param editablePaths     the paths, relative to the project, that the campaign can edit
	 * @param revision          the confirmed contract whose prompt tests a test revision session or a lint repair
	 *                          round examines, or empty for a session that writes a proposal
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code target} is absolute, or {@code proposalFile} or {@code draft} are
	 *                                  blank
	 */
	public ContractContext
	{
		requireThat(proposalFile, "proposalFile").isNotBlank();
		requireThat(draft, "draft").isNotBlank();
		requireThat(PortablePaths.isRooted(target), "isRooted(target)").isFalse();
		requireThat(role, "role").isNotNull();
		requireThat(profiles, "profiles").isNotNull();
		toolOutputBytes = Map.copyOf(toolOutputBytes);
		recorded = List.copyOf(recorded);
		editablePaths = Set.copyOf(editablePaths);
		requireThat(revision, "revision").isNotNull();
	}

	/**
	 * The confirmed contract whose prompt tests a test revision session examines or a lint repair round repairs. It
	 * holds the expected outcomes of every confirmed test case but not the salt, so it reveals none of their parts.
	 *
	 * @param kind          the kind of session
	 * @param examined      the identifiers of the prompt tests that the session examines, in order: one for a test
	 *                      revision, and every test that lint failed for a lint repair round
	 * @param proposalFile  the confirmed proposal file
	 * @param tests         the confirmed prompt tests, each in the form that a completed proposal holds it
	 * @param receivedFiles the hash of each file that the session's draft directory received and that a correction
	 *                      leaves unchanged, by its path relative to the draft directory: for a test revision, each
	 *                      file outside the examined test's directory; for a lint repair round, each file, since a
	 *                      round changes only the directories of the tests that it revises
	 * @param failures      why the proposal's lint trials cannot run, which a lint repair round repairs in its section
	 *                      for the whole proposal; empty for another session
	 */
	public record Revision(Kind kind, List<String> examined, ObjectNode proposalFile, ArrayNode tests,
		Map<Path, Sha256> receivedFiles, List<TrialCheckFailure> failures)
	{
		/**
		 * Creates the revision of a test revision session.
		 *
		 * @param test          the identifier of the prompt test that the session examines
		 * @param proposalFile  the confirmed proposal file
		 * @param tests         the confirmed prompt tests, each in the form that a completed proposal holds it
		 * @param receivedFiles the hash of each file that the session's draft directory received outside the examined
		 *                      test's directory, by its path relative to the draft directory
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code test} is blank
		 */
		public Revision(String test, ObjectNode proposalFile, ArrayNode tests, Map<Path, Sha256> receivedFiles)
		{
			this(Kind.TEST_REVISION, List.of(test), proposalFile, tests, receivedFiles);
		}

		/**
		 * Creates a revision whose proposal's lint trials can run.
		 *
		 * @param kind          the kind of session
		 * @param examined      the identifiers of the prompt tests that the session examines, in order
		 * @param proposalFile  the confirmed proposal file
		 * @param tests         the confirmed prompt tests, each in the form that a completed proposal holds it
		 * @param receivedFiles the hash of each file that the session's draft directory received and that a
		 *                      correction leaves unchanged, by its path relative to the draft directory
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code examined} is empty or holds a blank or repeated identifier, or a
		 *                                  test revision examines more than one test
		 */
		public Revision(Kind kind, List<String> examined, ObjectNode proposalFile, ArrayNode tests,
			Map<Path, Sha256> receivedFiles)
		{
			this(kind, examined, proposalFile, tests, receivedFiles, List.of());
		}

		/**
		 * Creates a revision.
		 *
		 * @param kind          the kind of session
		 * @param examined      the identifiers of the prompt tests that the session examines, in order
		 * @param proposalFile  the confirmed proposal file
		 * @param tests         the confirmed prompt tests, each in the form that a completed proposal holds it
		 * @param receivedFiles the hash of each file that the session's draft directory received and that a
		 *                      correction leaves unchanged, by its path relative to the draft directory
		 * @param failures      why the proposal's lint trials cannot run; empty unless the session is a lint repair
		 *                      round
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code examined} holds a blank or repeated identifier, is empty although
		 *                                  {@code failures} is empty, a test revision examines more than one test, or
		 *                                  a session other than a lint repair round has failures
		 */
		public Revision
		{
			requireThat(kind, "kind").isNotNull();
			examined = List.copyOf(examined);
			failures = List.copyOf(failures);
			if (kind != Kind.LINT_REPAIR)
				requireThat(failures, "failures").isEmpty();
			if (failures.isEmpty())
				requireThat(examined, "examined").isNotEmpty();
			requireThat(examined, "examined").doesNotContainDuplicates();
			for (String test : examined)
				requireThat(test, "test").isNotBlank();
			if (kind == Kind.TEST_REVISION)
				requireThat(examined, "examined").size().isEqualTo(1);
			requireThat(proposalFile, "proposalFile").isNotNull();
			requireThat(tests, "tests").isNotNull();
			receivedFiles = Map.copyOf(receivedFiles);
		}

		/**
		 * The kind of session that examines confirmed prompt tests.
		 */
		public enum Kind
		{
			/**
			 * A test revision, which examines one test and whose corrected test cases may not repeat a confirmed one.
			 */
			TEST_REVISION,
			/**
			 * A lint repair round, which repairs every test that lint failed and may keep test cases.
			 */
			LINT_REPAIR,
			/**
			 * A new set of test cases for every test whose earlier test cases lint trials ran, which keeps those test
			 * cases and adds others.
			 */
			FRESH_HELD_OUT
		}
	}

	/**
	 * Returns the name of a session's context file: {@link #NAME}, or the first of {@code cat-contract-2.json},
	 * {@code cat-contract-3.json} and so on that the project does not hold.
	 *
	 * @param project the session's project as it was before CAT added the session's files
	 * @return the file name, relative to the project
	 * @throws NullPointerException if {@code project} is null
	 */
	public static String name(Path project)
	{
		requireThat(project, "project").isNotNull();
		String name = NAME;
		for (int suffix = 2; Files.exists(project.resolve(name), LinkOption.NOFOLLOW_LINKS); ++suffix)
			name = STEM + suffix + ".json";
		return name;
	}

	/**
	 * Writes this context to a file. For each recorded prompt test, it writes the paths that the test's workspace links
	 * reach in the user's project, and no content of those files, so that a process that reads this file needs neither
	 * that project nor the test. When a workspace exceeds a limit, it writes why not all of those paths are known.
	 *
	 * @param json the JSON mapper
	 * @param file the file, which must not exist
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the file exists or cannot be written, or if a file that a recorded prompt test's
	 *                              link targets are looked up from cannot be read
	 */
	public void write(JsonMapper json, Path file) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(file, "file").isNotNull();
		ObjectNode root = json.createObjectNode();
		root.put("format_version", FORMAT_VERSION);
		root.put("proposal_file", proposalFile);
		root.put("draft", draft);
		root.put("target", PortablePaths.text(target));
		root.put("reports_exit_status", reportsExitStatus);
		ObjectNode roleNode = root.putObject("role");
		roleNode.put("model", role.model());
		roleNode.put("effort", role.effort());
		profiles.write(root.putObject("profiles"));
		ArrayNode limits = root.putArray("tool_output_bytes");
		List<Map.Entry<TrialProfile, Long>> entries = new ArrayList<>(toolOutputBytes.entrySet());
		// Profiles in label order keep the file the same for the same inventory
		entries.sort(Comparator.comparing(entry -> entry.getKey().label()));
		for (Map.Entry<TrialProfile, Long> entry : entries)
		{
			ObjectNode limit = limits.addObject();
			limit.put("model", entry.getKey().model());
			limit.put("effort", entry.getKey().effort());
			limit.put("tool_output_token_limit", entry.getKey().toolOutputTokenLimit());
			limit.put("bytes", entry.getValue());
		}
		ArrayNode recordedNodes = root.putArray("recorded");
		for (RecordedTest test : recorded)
		{
			ObjectNode node = recordedNodes.addObject();
			node.put("citation", test.citation());
			node.put("directory", PortablePaths.text(test.directory()));
			FoundLinkTargets linkTargets = test.findLinkTargets();
			ArrayNode targetNodes = node.putArray("link_targets");
			// Paths in order keep the file the same for the same links
			for (Path path : new TreeSet<>(linkTargets.paths()))
				targetNodes.add(PortablePaths.text(path));
			if (linkTargets.limitProblem().isPresent())
				node.put("link_targets_limit_problem", linkTargets.limitProblem().get());
			ArrayNode committed = node.putArray("committed_test_cases");
			for (TestCase testCase : test.committed())
			{
				ObjectNode testCaseNode = committed.addObject();
				TestValueJson.write(testCase.values(), testCaseNode.putArray("values"));
				testCaseNode.put(TestCase.EXPECTED_OUTCOME, testCase.expectedOutcome());
				if (!testCase.boundaryClass().isEmpty())
					testCaseNode.put(ValuesFile.BOUNDARY_CLASS, testCase.boundaryClass());
			}
		}
		ArrayNode editableNodes = root.putArray("editable_paths");
		// Paths in order keep the file the same for the same editable files
		for (Path path : new TreeSet<>(editablePaths))
			editableNodes.add(PortablePaths.text(path));
		if (revision.isPresent())
		{
			ObjectNode revisionNode = root.putObject("revision");
			revisionNode.put("kind", EnumNames.lowerCase(revision.get().kind()));
			ArrayNode examinedNodes = revisionNode.putArray("examined");
			for (String test : revision.get().examined())
				examinedNodes.add(test);
			revisionNode.set("confirmed_proposal", revision.get().proposalFile());
			revisionNode.set("confirmed_tests", revision.get().tests());
			ArrayNode receivedNodes = revisionNode.putArray("received_files");
			// Paths in order keep the file the same for the same draft directory
			for (Map.Entry<Path, Sha256> entry : new TreeMap<>(revision.get().receivedFiles()).entrySet())
			{
				receivedNodes.addObject().put("path", PortablePaths.text(entry.getKey())).
					put("sha256", entry.getValue().hex());
			}
			ArrayNode failureNodes = revisionNode.putArray("trial_check_failures");
			for (TrialCheckFailure failure : revision.get().failures())
			{
				ObjectNode failureNode = failureNodes.addObject();
				if (failure.scopeCondition().isPresent())
					failureNode.put("scope_condition", failure.scopeCondition().getAsInt());
				else
					failureNode.putNull("scope_condition");
				failureNode.put("evidence", failure.evidence());
			}
		}
		Files.writeString(file, json.writerWithDefaultPrettyPrinter().writeValueAsString(root), UTF_8,
			StandardOpenOption.CREATE_NEW);
	}

	/**
	 * Reads a context file.
	 *
	 * @param json the JSON mapper
	 * @param file the file
	 * @return the context
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the file cannot be read or is not a context file of this version
	 */
	public static ContractContext read(JsonMapper json, Path file) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(file, "file").isNotNull();
		JsonNode root;
		try
		{
			root = json.readTree(Files.readString(file, UTF_8));
		}
		catch (JacksonException e)
		{
			throw new IOException(file + " is not JSON: " + e.getOriginalMessage(), e);
		}
		if (root == null || root.path("format_version").asInt() != FORMAT_VERSION)
			throw new IOException(file + " is not a version " + FORMAT_VERSION + " contract context file");
		try
		{
			List<RecordedTest> recorded = new ArrayList<>();
			for (JsonNode node : root.path("recorded"))
			{
				List<TestCase> committed = new ArrayList<>();
				for (JsonNode testCase : node.path("committed_test_cases"))
				{
					committed.add(new TestCase(TestValueJson.read(testCase.get("values")),
						testCase.path(TestCase.EXPECTED_OUTCOME).asString(),
						testCase.path(ValuesFile.BOUNDARY_CLASS).asString("")));
				}
				if (!(node.get("link_targets") instanceof ArrayNode targetNodes))
				{
					throw new IOException(file + " is not a valid contract context file: a recorded prompt test lacks " +
						"its link targets");
				}
				Set<Path> linkTargets = new HashSet<>();
				for (JsonNode target : targetNodes)
					linkTargets.add(Path.of(target.asString()));
				Optional<String> limitProblem = Optional.ofNullable(node.get("link_targets_limit_problem")).
					map(JsonNode::asString);
				recorded.add(new RecordedTest(node.path("citation").asString(),
					Path.of(node.path("directory").asString()), committed,
					new FoundLinkTargets(linkTargets, limitProblem)));
			}
			Map<TrialProfile, Long> toolOutputBytes = new HashMap<>();
			for (JsonNode limit : root.path("tool_output_bytes"))
			{
				TrialProfile profile = TrialProfile.stored(limit.path("model").asString(),
					limit.path("effort").asString());
				int tokens = limit.path("tool_output_token_limit").asInt();
				if (tokens != 0)
					profile = profile.withToolOutputTokenLimit(tokens);
				toolOutputBytes.put(profile, limit.path("bytes").asLong());
			}
			Set<Path> editablePaths = new HashSet<>();
			for (JsonNode editable : root.path("editable_paths"))
				editablePaths.add(Path.of(editable.asString()));
			JsonNode role = root.path("role");
			Optional<Revision> revision = Optional.empty();
			JsonNode revisionNode = root.get("revision");
			if (revisionNode != null)
			{
				if (!(revisionNode.get("confirmed_proposal") instanceof ObjectNode proposalFile) ||
					!(revisionNode.get("confirmed_tests") instanceof ArrayNode tests))
				{
					throw new IOException(file + " is not a valid contract context file: its revision lacks the " +
						"confirmed proposal or tests");
				}
				Map<Path, Sha256> receivedFiles = new HashMap<>();
				for (JsonNode received : revisionNode.path("received_files"))
				{
					receivedFiles.put(Path.of(received.path("path").asString()),
						new Sha256(received.path("sha256").asString()));
				}
				List<String> examined = new ArrayList<>();
				for (JsonNode test : revisionNode.path("examined"))
					examined.add(test.asString());
				List<TrialCheckFailure> failures = new ArrayList<>();
				for (JsonNode failure : revisionNode.path("trial_check_failures"))
				{
					OptionalInt scopeCondition = OptionalInt.empty();
					if (failure.path("scope_condition").isInt())
						scopeCondition = OptionalInt.of(failure.path("scope_condition").asInt());
					failures.add(new TrialCheckFailure(scopeCondition, failure.path("evidence").asString()));
				}
				revision = Optional.of(new Revision(EnumNames.parse(revisionNode.path("kind").asString(),
					Revision.Kind.class), examined, proposalFile, tests, receivedFiles, failures));
			}
			return new ContractContext(root.path("proposal_file").asString(), root.path("draft").asString(),
				Path.of(root.path("target").asString()), root.path("reports_exit_status").asBoolean(),
				TrialProfile.stored(role.path("model").asString(), role.path("effort").asString()),
				ProfileEvidence.read(root.path("profiles")), toolOutputBytes, recorded, editablePaths, revision);
		}
		catch (IllegalArgumentException | NullPointerException e)
		{
			throw new IOException(file + " is not a valid contract context file: " + e.getMessage(), e);
		}
	}
}
