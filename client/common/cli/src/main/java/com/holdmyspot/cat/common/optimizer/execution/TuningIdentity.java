package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * What the assertion tuning trials of an evaluated assertion, and the texts that were tuned on them, depend on.
 * <p>
 * Two identities are equal when the assertion's requirement and evidence scope, the boundary classes of its test cases,
 * the fixtures of its test cases and the text that the user wrote in {@code scenario.md} are equal. A fixture covers
 * the test's workspace files only for an assertion whose evidence scope reads them, which is {@code actions}, and an
 * assertion that declares no scope reads the actions. The identity leaves out the assertion's tool and its
 * {@code judge_reason}, which the evaluator setting's assertion identity covers.
 *
 * @param requirement       the identifier of the requirement that the assertion checks
 * @param requirementDigest the digest of the requirement's description, source, trigger and behaviors
 * @param evidenceScope     the lower-case name of what the assertion's evaluator reads
 * @param boundaryClasses   the distinct boundary classes of the test cases, sorted, without the empty class
 * @param fixtureDigests    the digest of each test case's fixture, in the order of the test cases
 * @param assertionDigest   the digest of the assertion text that the user wrote in {@code scenario.md}
 */
public record TuningIdentity(String requirement, String requirementDigest, String evidenceScope,
	List<String> boundaryClasses, List<String> fixtureDigests, String assertionDigest)
{
	/**
	 * Creates an identity.
	 *
	 * @param requirement       the identifier of the requirement
	 * @param requirementDigest the digest of the requirement
	 * @param evidenceScope     the lower-case name of what the evaluator reads
	 * @param boundaryClasses   the boundary classes
	 * @param fixtureDigests    the digest of each test case's fixture
	 * @param assertionDigest   the digest of the user's assertion text
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if a text is blank or {@code fixtureDigests} is empty
	 */
	public TuningIdentity
	{
		requireThat(requirement, "requirement").isNotBlank();
		requireThat(requirementDigest, "requirementDigest").isNotBlank();
		requireThat(evidenceScope, "evidenceScope").isNotBlank();
		requireThat(boundaryClasses, "boundaryClasses").isNotNull();
		requireThat(fixtureDigests, "fixtureDigests").isNotEmpty();
		requireThat(assertionDigest, "assertionDigest").isNotBlank();
		boundaryClasses = List.copyOf(boundaryClasses);
		fixtureDigests = List.copyOf(fixtureDigests);
	}

	/**
	 * Returns the identity of an evaluated assertion.
	 *
	 * @param test      the assertion's prompt test, whose workspace files are part of each test case's fixture
	 * @param assertion the evaluated assertion, with the text that the user wrote
	 * @param cases     the test cases that the assertion tuning trials answer
	 * @return the identity
	 * @throws NullPointerException     if an argument is null
	 * @throws IllegalArgumentException if {@code cases} is empty
	 */
	public static TuningIdentity of(PromptTest test, EvaluatedAssertion assertion, List<TestCase> cases)
	{
		requireThat(test, "test").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(cases, "cases").isNotEmpty();
		Requirement requirement = assertion.requirement();
		StringBuilder requirementText = new StringBuilder().append(requirement.description()).append('\0').
			append(requirement.source()).append('\0').append(requirement.trigger());
		for (String behavior : requirement.behaviors())
			requirementText.append('\0').append(behavior);
		// An assertion that declares no scope reads the actions
		EvidenceScope scope = assertion.scope();

		// Only an evaluator that reads the trial's project reads the workspace files
		StringBuilder workspace = new StringBuilder();
		if (scope == EvidenceScope.ACTIONS)
		{
			for (WorkspaceFile file : test.workspaceFiles())
				workspace.append(file.path()).append('\0').append(Sha256.of(file.bytes()).hex()).append('\0');
		}
		String workspaceDigest = digest(workspace.toString());
		SortedSet<String> boundaryClasses = new TreeSet<>();
		List<String> fixtures = new ArrayList<>(cases.size());
		for (TestCase testCase : cases)
		{
			if (!testCase.boundaryClass().isEmpty())
				boundaryClasses.add(testCase.boundaryClass());
			StringBuilder fixture = new StringBuilder();
			for (Map.Entry<String, String> value : testCase.describedValues().entrySet())
				fixture.append(value.getKey()).append('\0').append(value.getValue()).append('\0');
			fixture.append(testCase.expectedOutcome()).append('\0').append(workspaceDigest);
			fixtures.add(digest(fixture.toString()));
		}
		return new TuningIdentity(requirement.id(), digest(requirementText.toString()), EnumNames.lowerCase(scope),
			List.copyOf(boundaryClasses), fixtures, digest(assertion.assertion().statement()));
	}

	/**
	 * Returns the digest of a text.
	 *
	 * @param text the text
	 * @return the digest in lowercase hexadecimal
	 */
	private static String digest(String text)
	{
		return Sha256.of(text.getBytes(UTF_8)).hex();
	}
}
