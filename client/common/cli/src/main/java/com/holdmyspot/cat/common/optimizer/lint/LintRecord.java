package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What a prompt test held when it passed lint: one digest for each component of the test, by the component's name.
 * <p>
 * The components are {@code scenario}, {@code workspace}, {@code examples}, {@code test_case_<n>} for each linted
 * test case, {@code rubric}, {@code tool_<name>} for each built-in tool that the test uses, and
 * {@code judge_version}.
 *
 * @param components the digest of each component, by name, sorted by name
 */
public record LintRecord(Map<String, Sha256> components)
{
	/**
	 * The prefix of the name of a linted test case's component, which is followed by the test case's position.
	 */
	static final String TEST_CASE_PREFIX = "test_case_";

	/**
	 * Creates a lint record.
	 *
	 * @param components the digest of each component, by name
	 * @throws NullPointerException     if {@code components}, a name or a digest is null
	 * @throws IllegalArgumentException if {@code components} is empty or a name is blank
	 */
	public LintRecord
	{
		requireThat(components, "components").isNotEmpty();
		Map<String, Sha256> sorted = new TreeMap<>();
		for (Map.Entry<String, Sha256> component : components.entrySet())
		{
			requireThat(component.getKey(), "name").isNotBlank();
			requireThat(component.getValue(), "components.get(name)").
				withContext(component.getKey(), "name").isNotNull();
			sorted.put(component.getKey(), component.getValue());
		}
		components = Collections.unmodifiableMap(sorted);
	}

	/**
	 * Compares this record, which the test passed lint with, with the components of the test as it is now.
	 * <p>
	 * A recorded test case's component matches when the test still holds a test case with the same digest, wherever it
	 * stands, so a test case that a later campaign added leaves the record in force. Every other component must be
	 * equal.
	 *
	 * @param current the components of the test as it is now, with a component for each of its current test cases
	 * @return {@link LintMatch.Matches}, or {@link LintMatch.Changed} naming each recorded component that differs or is
	 *         missing and each current one that the record lacks, sorted by name
	 * @throws NullPointerException if {@code current} is null
	 */
	public LintMatch compare(LintRecord current)
	{
		requireThat(current, "current").isNotNull();
		Set<Sha256> currentTestCases = new HashSet<>();
		for (Map.Entry<String, Sha256> component : current.components.entrySet())
		{
			if (component.getKey().startsWith(TEST_CASE_PREFIX))
				currentTestCases.add(component.getValue());
		}
		SortedSet<String> changed = new TreeSet<>();
		for (Map.Entry<String, Sha256> recorded : components.entrySet())
		{
			String name = recorded.getKey();
			if (name.startsWith(TEST_CASE_PREFIX))
			{
				if (!currentTestCases.contains(recorded.getValue()))
					changed.add(name);
			}
			else if (!recorded.getValue().equals(current.components.get(name)))
				changed.add(name);
		}
		for (String name : current.components.keySet())
		{
			if (!name.startsWith(TEST_CASE_PREFIX) && !components.containsKey(name))
				changed.add(name);
		}
		if (changed.isEmpty())
			return new LintMatch.Matches();
		return new LintMatch.Changed(List.copyOf(changed));
	}
}
