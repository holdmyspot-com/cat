package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The consistency checks of a guard pilot: for each evaluated assertion of each harness whose certified evaluator is
 * not the xhigh tier, the tier that evaluates it and its frozen text.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 */
public final class PilotChecks
{
	private static final PilotChecks NONE = new PilotChecks(Map.of());
	private final Map<Harness, Map<String, Map<String, PilotCheck>>> byHarness;

	/**
	 * One assertion's check.
	 *
	 * @param harness     the harness whose certified evaluator the check runs
	 * @param testId      the identifier of the assertion's prompt test
	 * @param assertionId the identifier of the assertion
	 * @param check       the check
	 */
	public record Entry(Harness harness, String testId, String assertionId, PilotCheck check)
	{
		/**
		 * Creates an entry.
		 *
		 * @param harness     the harness whose certified evaluator the check runs
		 * @param testId      the identifier of the assertion's prompt test
		 * @param assertionId the identifier of the assertion
		 * @param check       the check
		 * @throws NullPointerException     if any argument is null
		 * @throws IllegalArgumentException if {@code testId} or {@code assertionId} are blank
		 */
		public Entry
		{
			requireThat(harness, "harness").isNotNull();
			requireThat(testId, "testId").isNotBlank();
			requireThat(assertionId, "assertionId").isNotBlank();
			requireThat(check, "check").isNotNull();
		}
	}

	/**
	 * Returns the checks of a pilot that checks nothing.
	 *
	 * @return no checks
	 */
	public static PilotChecks none()
	{
		return NONE;
	}

	/**
	 * Returns the checks of some assertions.
	 *
	 * @param entries the checks. A later entry for the same assertion of the same harness replaces an earlier one.
	 * @return the checks
	 * @throws NullPointerException if {@code entries} is null
	 */
	public static PilotChecks of(List<Entry> entries)
	{
		requireThat(entries, "entries").isNotNull();
		Map<Harness, Map<String, Map<String, PilotCheck>>> byHarness = new EnumMap<>(Harness.class);
		for (Entry entry : entries)
		{
			byHarness.computeIfAbsent(entry.harness(), _ -> new TreeMap<>()).
				computeIfAbsent(entry.testId(), _ -> new TreeMap<>()).put(entry.assertionId(), entry.check());
		}
		return new PilotChecks(byHarness);
	}

	/**
	 * Creates the checks.
	 *
	 * @param byHarness the check of each assertion, by harness, test and assertion
	 */
	private PilotChecks(Map<Harness, Map<String, Map<String, PilotCheck>>> byHarness)
	{
		this.byHarness = byHarness;
	}

	/**
	 * Returns the checks of a test in a harness.
	 *
	 * @param harness the harness, or {@code null} for a pilot whose profiles are not assigned to a harness, which the
	 *                checks serve if they are for one harness only
	 * @param testId  the identifier of the prompt test
	 * @return the check of each assertion that has one, by assertion identifier, in the order of the identifiers
	 * @throws NullPointerException if {@code testId} is null
	 */
	public Map<String, PilotCheck> forTest(Harness harness, String testId)
	{
		requireThat(testId, "testId").isNotNull();
		Harness checked = harness;
		if (checked == null)
		{
			if (byHarness.size() != 1)
				return Map.of();
			checked = byHarness.keySet().iterator().next();
		}
		Map<String, Map<String, PilotCheck>> tests = byHarness.get(checked);
		if (tests == null)
			return Map.of();
		Map<String, PilotCheck> checks = tests.get(testId);
		if (checks == null)
			return Map.of();
		return Collections.unmodifiableMap(checks);
	}

	/**
	 * Returns a description of the checks of a test in a harness, which changes with any change to what the checks
	 * run: the assertion, the tier's model and effort, and the text.
	 *
	 * @param harness the harness, or {@code null} for a pilot whose profiles are not assigned to a harness
	 * @param testId  the identifier of the prompt test
	 * @return the digest, or {@code null} if the test has no check in the harness
	 * @throws NullPointerException if {@code testId} is null
	 */
	public Sha256 digest(Harness harness, String testId)
	{
		Map<String, PilotCheck> checks = forTest(harness, testId);
		if (checks.isEmpty())
			return null;
		StringBuilder description = new StringBuilder(128);
		for (Map.Entry<String, PilotCheck> check : checks.entrySet())
		{
			description.append(check.getKey()).append('\n').append(check.getValue().resolution().model()).append('\n').
				append(check.getValue().resolution().effort()).append('\n').append(check.getValue().text().length()).
				append('\n').append(check.getValue().text()).append('\n');
		}
		return Sha256.of(description.toString().getBytes(UTF_8));
	}
}
