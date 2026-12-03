package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.ValuesFile;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Validates the new test cases that a session wrote for prompt tests that passed lint. Every earlier test case of such
 * a test stays committed, so the new ones are the test cases that the test's values file adds to them. A new set must
 * give each boundary class that the test already has a test case with a new expected outcome, give the test at least
 * {@value Proposal#MINIMUM_OUTCOMES} new expected outcomes, and repeat no earlier expected outcome, ignoring case and
 * spacing. It may change no file but the tests' values files.
 * <p>
 * No problem that this class returns names a part of the split, because the contract author reads it.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
final class FreshHeldOutCheck
{
	private final ProposalCheck check;
	private final ObjectNode proposalFile;
	/**
	 * Every confirmed prompt test, each in its completed form, by directory.
	 */
	private final Map<Path, ObjectNode> confirmed = new HashMap<>();
	/**
	 * The test cases of each examined test before the new set, by the test's identifier, in order.
	 */
	private final Map<String, List<TestCase>> earlier = new LinkedHashMap<>();
	private final Map<String, Path> directories = new LinkedHashMap<>();

	/**
	 * Creates a validator.
	 *
	 * @param check        validates proposal files against the target's recorded prompt tests
	 * @param proposalFile the confirmed proposal file
	 * @param tests        the confirmed prompt tests, each in the form that a completed proposal holds it
	 * @param examined     the identifiers of the prompt tests that receive new test cases, in order
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code examined} is empty, repeats a test or names a test that {@code tests}
	 *                                  does not hold, or {@code tests} holds a test without a draft directory
	 */
	FreshHeldOutCheck(ProposalCheck check, ObjectNode proposalFile, ArrayNode tests, List<String> examined)
	{
		requireThat(check, "check").isNotNull();
		requireThat(proposalFile, "proposalFile").isNotNull();
		requireThat(tests, "tests").isNotNull();
		requireThat(examined, "examined").isNotEmpty().doesNotContainDuplicates();
		this.check = check;
		this.proposalFile = proposalFile.deepCopy();
		Map<String, ObjectNode> byId = new HashMap<>();
		for (JsonNode node : tests)
		{
			JsonNode draft = node.get("draft");
			if (draft == null)
				throw new IllegalArgumentException("The confirmed test " + node.get("id") + " has no draft directory");
			byId.put(node.get("id").asString(), (ObjectNode) node);
			confirmed.put(Path.of(draft.get("directory").asString()), ((ObjectNode) node).deepCopy());
		}
		for (String test : examined)
		{
			ObjectNode node = byId.get(test);
			if (node == null)
				throw new IllegalArgumentException("The confirmed contract has no test " + test);
			List<TestCase> testCases = new ArrayList<>(
				ProposalCheck.testCases(node.path(ProposalSchema.COMMITTED_TEST_CASES)));
			testCases.addAll(ProposalCheck.testCases(node.path("test_cases")));
			earlier.put(test, List.copyOf(testCases));
			directories.put(test, Path.of(node.get("draft").get("directory").asString()));
		}
	}

	/**
	 * Returns the directories of the tests that receive new test cases.
	 *
	 * @return the directories, relative to the draft directories, in the order of the tests
	 */
	List<Path> directories()
	{
		return List.copyOf(directories.values());
	}

	/**
	 * Returns the directory of a test that receives new test cases.
	 *
	 * @param test the test's identifier
	 * @return the directory, relative to the draft directories
	 * @throws IllegalArgumentException if the session does not examine {@code test}
	 */
	Path directory(String test)
	{
		Path directory = directories.get(test);
		if (directory == null)
			throw new IllegalArgumentException("The session does not examine the test " + test);
		return directory;
	}

	/**
	 * Returns the test cases of each test that receives new ones, as they were before the new set.
	 *
	 * @return the test cases, by the test's identifier
	 */
	Map<String, List<TestCase>> earlier()
	{
		return earlier;
	}

	/**
	 * Returns the problems of the files that a session changed other than the values files of the tests that
	 * received new test cases.
	 *
	 * @param draftName the name of the session's draft directory, relative to its project
	 * @param changed   the files that differ from what the draft directory received, relative to the draft directory
	 * @return a problem for each other file
	 */
	List<String> outsideProblems(String draftName, List<Path> changed)
	{
		Set<Path> allowed = new HashSet<>();
		StringJoiner names = new StringJoiner("`, `", "`", "`");
		for (Path directory : directories.values())
		{
			Path values = directory.resolve(ValuesFile.NAME);
			allowed.add(values);
			names.add(draftName + "/" + PortablePaths.text(values));
		}
		List<String> problems = new ArrayList<>();
		for (Path file : changed)
		{
			if (allowed.contains(file))
				continue;
			problems.add(draftName + "/" + PortablePaths.text(file) + ": the new test cases change only " + names +
				"; restore this file as the session received it");
		}
		return problems;
	}

	/**
	 * Validates the draft directory of a session that wrote new test cases.
	 *
	 * @param project         the session's project, which holds the draft directory; problems name files relative to
	 *                        it
	 * @param authored        the directory that held the project's files, with each symbolic link intact, when the
	 *                        contract author ran
	 * @param draft           the session's draft directory, which holds the examined prompt tests' files
	 * @param observedSources the prompt sources that the harness reported loading when the contract author ran
	 * @param profiles        the profile evidence that the confirmed proposal was derived with
	 * @param salt            the salt that validates the contract
	 * @return the contract that the draft directory gives, with the examined tests' earlier test cases committed and
	 *   the assertion examples of the draft directory's tests that the session did not receive left out
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws InvalidProposalException if the contract is invalid, or an examined test's new test cases break a rule
	 *                                  of this class
	 * @throws java.io.UncheckedIOException if a file cannot be read
	 */
	DerivedProposal validate(Path project, Path authored, Path draft, String observedSources,
		ProfileEvidence profiles, long salt) throws InvalidProposalException
	{
		requireThat(project, "project").isNotNull();
		requireThat(authored, "authored").isNotNull();
		requireThat(draft, "draft").isNotNull();
		requireThat(observedSources, "observedSources").isNotNull();
		requireThat(profiles, "profiles").isNotNull();
		Map<Path, ObjectNode> fixed = new HashMap<>(confirmed);
		for (Path directory : directories.values())
			fixed.remove(directory);
		ProposalCheck.Assessment assessment = check.inspectStored(proposalFile.deepCopy(), project, authored, draft,
			observedSources, profiles, salt, fixed, earlier);
		if (!assessment.problems().isEmpty())
			throw new InvalidProposalException(assessment.problems());
		DerivedProposal proposal = assessment.proposal().orElseThrow();
		List<String> problems = new ArrayList<>();
		for (Map.Entry<String, List<TestCase>> entry : earlier.entrySet())
		{
			PromptTest after = proposal.contract().findTest(entry.getKey()).orElseThrow();
			String valuesFile = PortablePaths.text(project.relativize(draft.resolve(directory(entry.getKey())))) + "/" +
				ValuesFile.NAME;
			problems.addAll(problems(valuesFile, entry.getValue(), after));
		}
		if (!problems.isEmpty())
			throw new InvalidProposalException(problems);
		return proposal;
	}

	/**
	 * Returns the problems of one test's new test cases.
	 *
	 * @param valuesFile the test's values file, relative to the project
	 * @param earlier    the test's test cases before the new set
	 * @param after      the test as the draft directory gives it, whose committed test cases are the earlier ones
	 * @return the problems
	 */
	private static List<String> problems(String valuesFile, List<TestCase> earlier, PromptTest after)
	{
		List<String> problems = new ArrayList<>();
		List<TestCase> committed = after.committedTestCases();
		for (int i = 0; i < committed.size() && i < earlier.size(); ++i)
		{
			TestCase kept = earlier.get(i);
			if (!committed.get(i).boundaryClass().equals(kept.boundaryClass()))
			{
				problems.add(valuesFile + ": the test case with the expected outcome \"" + kept.expectedOutcome() +
					"\" keeps its boundary class `" + kept.boundaryClass() + "`; restore it");
			}
		}
		Set<String> existing = new HashSet<>();
		Set<String> classes = new LinkedHashSet<>();
		List<BoundaryClassCheck.Entry> entries = new ArrayList<>();
		for (TestCase testCase : earlier)
		{
			existing.add(Split.normalize(testCase.expectedOutcome()));
			if (!testCase.boundaryClass().isEmpty())
				classes.add(testCase.boundaryClass());
			entries.add(entry(valuesFile, testCase, true));
		}
		Set<String> newOutcomes = new LinkedHashSet<>();
		Set<String> classesWithNew = new HashSet<>();
		for (TestCase testCase : after.testCases())
		{
			String outcome = Split.normalize(testCase.expectedOutcome());
			entries.add(entry(valuesFile, testCase, false));
			if (existing.contains(outcome))
			{
				problems.add(valuesFile + ": the new test case with the expected outcome \"" +
					testCase.expectedOutcome() + "\" in the boundary class `" + testCase.boundaryClass() + "` repeats " +
					"the expected outcome of an existing test case, ignoring case and spacing. Write the expected " +
					"outcome as the new test case's own result, which differs from every existing one");
				continue;
			}
			newOutcomes.add(outcome);
			classesWithNew.add(testCase.boundaryClass());
		}
		problems.addAll(BoundaryClassCheck.consistency(valuesFile, entries));
		for (String boundaryClass : classes)
		{
			if (!classesWithNew.contains(boundaryClass))
			{
				problems.add(valuesFile + ": the boundary class `" + boundaryClass + "` has no new test case with an " +
					"expected outcome that differs from every existing one. Add one, so that every boundary class " +
					"has a test case that nothing earlier has shown");
			}
		}
		if (newOutcomes.size() < Proposal.MINIMUM_OUTCOMES)
		{
			problems.add(valuesFile + ": the new test cases have " + newOutcomes.size() + " distinct expected " +
				"outcome(s), but each test needs at least " + Proposal.MINIMUM_OUTCOMES + " new ones. Add test cases " +
				"with new expected outcomes");
		}
		return problems;
	}

	/**
	 * Returns a test case as the boundary class check reads it.
	 *
	 * @param valuesFile the test's values file, relative to the project
	 * @param testCase   the test case
	 * @param committed  whether the test case is an earlier one
	 * @return the entry
	 */
	private static BoundaryClassCheck.Entry entry(String valuesFile, TestCase testCase, boolean committed)
	{
		return new BoundaryClassCheck.Entry(valuesFile + ": the test case with the expected outcome \"" +
			testCase.expectedOutcome() + "\"", testCase.expectedOutcome(), testCase.boundaryClass(), committed);
	}
}
