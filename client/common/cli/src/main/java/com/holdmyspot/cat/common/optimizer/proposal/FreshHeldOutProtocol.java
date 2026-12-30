package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.Replaced;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.ValueGenerators;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.FreshHeldOut;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.ContractContext.Revision.Kind;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Creates the request for the new test cases of the prompt tests that passed lint, and validates the session's result.
 * <p>
 * One contract author session writes new test cases for every such test, in a new draft directory that holds a copy of
 * each test's files. The request gives each test's identifier, directory and boundary classes with the expected
 * outcomes that the test already uses, and names no part of the split. The session adds test cases to the tests'
 * values files and changes no other file. CAT validates the result as it validates a stored proposal, keeps every
 * earlier test case of each test as a committed one, which the split places in the development part, and returns the
 * problems of a refused result to the session once.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class FreshHeldOutProtocol
{
	private static final Duration TIME_LIMIT = Duration.ofMinutes(30);
	private static final String PROMPT_RESOURCE = "/optimizer/proposal/fresh-held-out.md";
	/**
	 * The turn that returns the problems of a refused result to the session, which is the test revision's.
	 */
	private static final String CORRECTION_RESOURCE = "/optimizer/proposal/test-revision-correction.md";
	private final JsonMapper json;
	private final ProposalSchema schema;
	private final ContractAuthorProtocol contractAuthor;
	private final PromptTemplate prompt;
	private final PromptTemplate correction;

	/**
	 * Creates the request builder and result validator.
	 *
	 * @param json           the operation-owned JSON mapper
	 * @param schema         the proposal schema
	 * @param contractAuthor the campaign's contract author protocol, which names the target and the user's goal and
	 *                       validates the contract
	 * @throws NullPointerException if any of the arguments are null
	 * @throws UncheckedIOException if a packaged prompt cannot be read
	 */
	public FreshHeldOutProtocol(JsonMapper json, ProposalSchema schema, ContractAuthorProtocol contractAuthor)
	{
		requireThat(json, "json").isNotNull();
		requireThat(schema, "schema").isNotNull();
		requireThat(contractAuthor, "contractAuthor").isNotNull();
		this.json = json;
		this.schema = schema;
		this.contractAuthor = contractAuthor;
		this.prompt = PromptTemplate.load(PROMPT_RESOURCE);
		this.correction = PromptTemplate.load(CORRECTION_RESOURCE);
	}

	/**
	 * Returns the request for new test cases. The session's draft directory starts with a copy of each test's files,
	 * without the assertion examples that CAT keeps.
	 *
	 * @param promptSystem the directory that holds the prompt system, which the session works in so that the harness
	 *                     loads it as it would in a trial
	 * @param fresh        what the session writes new test cases for
	 * @return a request whose role is {@link SessionRole#CONTRACT_AUTHOR} and whose part is
	 *   {@link Part#DEVELOPMENT}, which returns the problems of a refused result to the session once
	 * @throws NullPointerException if any of the arguments are null
	 * @throws UncheckedIOException if a file cannot be read
	 */
	public SessionRequest request(Path promptSystem, Fresh fresh)
	{
		requireThat(promptSystem, "promptSystem").isNotNull();
		requireThat(fresh, "fresh").isNotNull();
		DerivedProposal current = fresh.current();
		FreshHeldOutCheck check = check(fresh);
		List<Path> directories = check.directories();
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
		ContractAuthorFiles files = contractAuthor.files(promptSystem, fresh.profiles(), Set.of(), draft ->
		{
			for (Path directory : directories)
				DraftDirectory.copyTestForRevision(currentDraft, directory, draft);
		}, Optional.of(revision(fresh, receivedFiles)));
		String turn = prompt.fill(Map.ofEntries(Map.entry("target_prompt_file", contractAuthor.targetPromptFile()),
			Map.entry("goal", contractAuthor.goal()), Map.entry("tests", tests(fresh, check)),
			Map.entry("generators", ValueGenerators.describeAll()),
			Map.entry("draft_directory", files.draft()), Map.entry("launcher", contractAuthor.launcher()),
			Map.entry("context_file", files.contextFile())));
		FollowUp correct = result -> correction(result, promptSystem, fresh, files);
		return new SessionRequest(SessionRole.CONTRACT_AUTHOR, Part.DEVELOPMENT, promptSystem, List.of(turn),
			List.of(), TIME_LIMIT, contractAuthor.role(), files, List.of(), Optional.of(correct));
	}

	/**
	 * Returns the tests of a request as a Markdown list: each test's identifier and directory, and under it each
	 * boundary class with the expected outcomes that the test's test cases use. It names no part.
	 *
	 * @param fresh what the session writes new test cases for
	 * @param check the session's validator
	 * @return the list
	 */
	private static String tests(Fresh fresh, FreshHeldOutCheck check)
	{
		StringJoiner tests = new StringJoiner("\n");
		for (String id : fresh.tests())
		{
			tests.add("- `" + id + "`, in the directory `" + PortablePaths.text(check.directory(id)) + "`");
			Map<String, Set<String>> outcomes = new LinkedHashMap<>();
			for (TestCase testCase : check.earlier().get(id))
			{
				outcomes.computeIfAbsent(testCase.boundaryClass(), _ -> new LinkedHashSet<>()).
					add(testCase.expectedOutcome());
			}
			for (Map.Entry<String, Set<String>> entry : outcomes.entrySet())
			{
				StringJoiner used = new StringJoiner("; ");
				for (String outcome : entry.getValue())
					used.add("\"" + outcome + "\"");
				String name = "untagged";
				if (!entry.getKey().isEmpty())
					name = "`" + entry.getKey() + "`";
				tests.add("\t- " + name + ": " + used);
			}
		}
		return tests.toString();
	}

	/**
	 * Returns the confirmed contract that a session receives in its context file.
	 *
	 * @param fresh         what the session writes new test cases for
	 * @param receivedFiles the hash of each file that the session's draft directory receives, by its path relative to
	 *                      the draft directory
	 * @return the proposal file, the prompt tests in the form that a completed proposal holds them, and the files that
	 *   the draft directory receives
	 */
	private ContractContext.Revision revision(Fresh fresh, Map<Path, Sha256> receivedFiles)
	{
		ArrayNode tests = tests(fresh.current());
		for (JsonNode test : tests)
			ProposalSchema.omitExamples((ObjectNode) test);
		return new ContractContext.Revision(Kind.FRESH_HELD_OUT, fresh.tests(), proposalFile(fresh.current()), tests,
			receivedFiles);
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
	 * Returns the problems of a refused session that belong to each test that the session wrote new test cases for. A
	 * problem that names a file of one such test belongs to that test; any other problem belongs to every such test.
	 *
	 * @param fresh    what the session wrote new test cases for
	 * @param problems the problems for which the session's result was refused
	 * @return the problems of each test, by test identifier, in the order of {@code fresh}'s tests
	 * @throws NullPointerException if any of the arguments are null
	 */
	public Map<String, List<String>> problemsByTest(Fresh fresh, List<String> problems)
	{
		requireThat(fresh, "fresh").isNotNull();
		requireThat(problems, "problems").isNotNull();
		FreshHeldOutCheck check = check(fresh);
		Map<String, String> directories = new LinkedHashMap<>();
		for (String test : fresh.tests())
			directories.put(test, "/" + PortablePaths.text(check.directory(test)) + "/");
		Map<String, List<String>> byTest = new LinkedHashMap<>();
		for (String test : fresh.tests())
			byTest.put(test, new ArrayList<>());
		for (String problem : problems)
		{
			List<String> owners = new ArrayList<>();
			for (Map.Entry<String, String> entry : directories.entrySet())
			{
				if (problem.contains(entry.getValue()))
					owners.add(entry.getKey());
			}
			if (owners.isEmpty())
				owners.addAll(fresh.tests());
			for (String owner : owners)
				byTest.get(owner).add(problem);
		}
		return byTest;
	}

	/**
	 * Returns the validator of a session's result.
	 *
	 * @param fresh what the session writes new test cases for
	 * @return the validator
	 */
	private FreshHeldOutCheck check(Fresh fresh)
	{
		DerivedProposal current = fresh.current();
		return new FreshHeldOutCheck(contractAuthor.check(), proposalFile(current), tests(current), fresh.tests());
	}

	/**
	 * Returns the turn that asks the session to correct its result.
	 *
	 * @param result       the session's result after it sent its answer
	 * @param promptSystem the directory that holds the prompt system, which the request named
	 * @param fresh        what the session writes new test cases for
	 * @param files        the files that the session's project received
	 * @return the turn that lists the result's problems, or empty if the result is valid
	 */
	private Optional<String> correction(SessionResult.Completed result, Path promptSystem, Fresh fresh,
		ContractAuthorFiles files)
	{
		try
		{
			validate(result, promptSystem, fresh);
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
	 * Validates a session's result and returns the proposal that holds the new test cases. The proposal's draft
	 * directory is a new one beside the current one: a copy of the current draft directory in which each affected
	 * test's values file is the one that the session left, so every other file, such as the assertion examples, is
	 * the current one.
	 *
	 * @param result       the session
	 * @param promptSystem the directory that holds the prompt system, which the request named
	 * @param fresh        what the session wrote new test cases for
	 * @return the proposal, whose affected tests hold their earlier test cases as committed ones and whose
	 *   {@link DerivedProposal#replaced() replaced} map has an entry for each affected test. The entry counts the
	 *   held-out test cases that this set and every earlier set of the test replaced, and holds the test cases that
	 *   this set wrote and those of earlier sets that the test still held unchanged.
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws InvalidProposalException if the result is invalid: it changes a file other than the affected tests'
	 *                                  values files, gives a boundary class that the test had no test case with a
	 *                                  new expected outcome, repeats an existing expected outcome, gives a test fewer
	 *                                  than 2 new expected outcomes, changes the boundary class of an earlier test
	 *                                  case, or makes the contract invalid
	 * @throws UncheckedIOException     if a file cannot be read or written
	 */
	public Result result(SessionResult.Completed result, Path promptSystem, Fresh fresh)
		throws InvalidProposalException
	{
		validate(result, promptSystem, fresh);
		DerivedProposal current = fresh.current();
		FreshHeldOutCheck check = check(fresh);
		Path effects = result.effects();
		String draftName = DraftDirectory.name(promptSystem);
		Path sessionDraft = effects.resolve(draftName);
		Map<String, Replaced> replaced = new LinkedHashMap<>(current.replaced());
		for (String id : fresh.tests())
		{
			PromptTest test = current.contract().findTest(id).orElseThrow();
			int heldOut = current.contract().split().testCases(test, Part.HELD_OUT).size();
			Replaced previous = current.replaced().get(id);
			if (previous != null)
				heldOut += previous.heldOut();
			replaced.put(id, new Replaced(check.earlier().get(id), heldOut, Optional.empty()));
		}
		ProposalCheck proposalCheck = contractAuthor.check();
		DerivedProposal proposal;
		try
		{
			Path draft = DraftDirectory.reviseValues(current.draft(), check.directories(), sessionDraft);
			proposal = contractAuthor.proposal(current.derivation(), draft, current.observedSources(),
				fresh.profiles(), current.contract().salt(), replaced);
			proposalCheck.writeSeeds(proposal.contract(), draft);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		return new Result(proposal.withReplaced(withWritten(current, proposal, replaced, fresh.tests())).
			withDerivedSources(current.derivedSources()).withExampleChecks(current.exampleChecks()).
			withEvaluatedReports(current.evaluatedReports()));
	}

	/**
	 * Records the test cases that new sets wrote in each test that receives a new set: those of earlier sets that the
	 * test still holds unchanged, and those of the new set.
	 *
	 * @param current  the proposal before the new set
	 * @param proposal the proposal that holds the new set
	 * @param replaced the replaced test cases of {@code proposal}, by test identifier
	 * @param tests    the identifiers of the tests that receive the new set
	 * @return the replaced test cases with the written ones, by test identifier
	 */
	private static Map<String, Replaced> withWritten(DerivedProposal current, DerivedProposal proposal,
		Map<String, Replaced> replaced, List<String> tests)
	{
		Map<String, Set<TestCase>> stillWritten = FreshHeldOut.added(current.contract(), current.replaced());
		Map<String, Replaced> withWritten = new LinkedHashMap<>(replaced);
		for (String id : tests)
		{
			Replaced entry = replaced.get(id);
			List<TestCase> written = new ArrayList<>(stillWritten.getOrDefault(id, Set.of()));
			Set<TestCase> earlier = new HashSet<>(entry.earlier());
			for (TestCase testCase : proposal.contract().findTest(id).orElseThrow().allTestCases())
			{
				if (!earlier.contains(testCase))
					written.add(testCase);
			}
			withWritten.put(id, new Replaced(entry.earlier(), entry.heldOut(), Optional.of(written)));
		}
		return withWritten;
	}

	/**
	 * Validates a session's result without changing a file.
	 *
	 * @param result       the session
	 * @param promptSystem the directory that holds the prompt system, which the request named
	 * @param fresh        what the session wrote new test cases for
	 * @return the contract that the session's draft directory gives
	 * @throws InvalidProposalException if the result is invalid
	 * @throws UncheckedIOException     if a file cannot be read
	 */
	private DerivedProposal validate(SessionResult.Completed result, Path promptSystem, Fresh fresh)
		throws InvalidProposalException
	{
		requireThat(result, "result").isNotNull();
		requireThat(promptSystem, "promptSystem").isNotNull();
		requireThat(fresh, "fresh").isNotNull();
		DerivedProposal current = fresh.current();
		FreshHeldOutCheck check = check(fresh);
		Path effects = result.effects();
		String draftName = DraftDirectory.name(promptSystem);
		DraftDirectory.restoreReturnedLinks(effects, draftName);
		Path draft = effects.resolve(draftName);
		DraftDirectory.requireCheckable(draft);
		List<Path> changed;
		try
		{
			changed = DraftDirectory.changedOutside(draft, List.of(),
				DraftDirectory.receivedFiles(current.draft(), check.directories()));
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		List<String> outside = check.outsideProblems(draftName, changed);
		if (!outside.isEmpty())
			throw new InvalidProposalException(outside);
		return check.validate(effects, promptSystem, draft, current.observedSources(), fresh.profiles(),
			current.contract().salt());
	}

	/**
	 * What a session writes new test cases for.
	 *
	 * @param current  the current proposal, whose draft directory holds the tests' files and whose contract holds
	 *                 their test cases
	 * @param profiles the profile evidence that the proposal was derived with
	 * @param tests    the identifiers of the prompt tests that receive new test cases, in order
	 */
	public record Fresh(DerivedProposal current, ProfileEvidence profiles, List<String> tests)
	{
		/**
		 * Creates what a session writes new test cases for.
		 *
		 * @param current  the current proposal
		 * @param profiles the profile evidence that the proposal was derived with
		 * @param tests    the identifiers of the prompt tests that receive new test cases, in order
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code tests} is empty, repeats a test or names a test that the proposal
		 *                                  lacks
		 */
		public Fresh
		{
			requireThat(current, "current").isNotNull();
			requireThat(profiles, "profiles").isNotNull();
			tests = List.copyOf(tests);
			requireThat(tests, "tests").isNotEmpty().doesNotContainDuplicates();
			for (String id : tests)
			{
				if (current.contract().findTest(id).isEmpty())
					throw new IllegalArgumentException("The proposal has no test `" + id + "`");
			}
		}
	}

	/**
	 * The outcome of a valid session.
	 *
	 * @param proposal the proposal that holds the new test cases, with its new draft directory
	 */
	public record Result(DerivedProposal proposal)
	{
		/**
		 * Creates a result.
		 *
		 * @param proposal the proposal that holds the new test cases
		 * @throws NullPointerException if {@code proposal} is null
		 */
		public Result
		{
			requireThat(proposal, "proposal").isNotNull();
		}
	}
}
