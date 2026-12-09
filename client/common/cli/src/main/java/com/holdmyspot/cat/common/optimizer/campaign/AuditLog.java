package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What a campaign's audits of its certified assertion evaluators recorded: how many trials the xhigh-tier evaluator
 * could have audited and did audit for each assertion, and the disagreements that wait for the user.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param counts the number of candidate and audited trials of each assertion and harness that has one
 * @param entries every disagreement, in the order the audits found them
 */
public record AuditLog(List<AuditCount> counts, List<AuditEntry> entries)
{
	/**
	 * A log with no audit.
	 */
	public static final AuditLog NONE = new AuditLog(List.of(), List.of());

	/**
	 * The number of trials of one assertion that one harness's evaluators decided in a session, which the audits could
	 * cover, and the number that they covered.
	 *
	 * @param test the identifier of the assertion's prompt test
	 * @param assertion the identifier of the assertion
	 * @param harness the harness whose evaluators decided and audited the trials
	 * @param audited the number of audited trials
	 * @param candidates the number of trials that the audits could cover, at least 1 and at least {@code audited}
	 */
	public record AuditCount(String test, String assertion, Harness harness, int audited, int candidates)
	{
		/**
		 * Creates a count.
		 *
		 * @param test the identifier of the assertion's prompt test
		 * @param assertion the identifier of the assertion
		 * @param harness the harness whose evaluators decided and audited the trials
		 * @param audited the number of audited trials
		 * @param candidates the number of trials that the audits could cover
		 * @throws NullPointerException if {@code test}, {@code assertion} or {@code harness} are null
		 * @throws IllegalArgumentException if {@code test} or {@code assertion} are blank, {@code audited} is negative,
		 *   or {@code candidates} is less than 1 or less than {@code audited}
		 */
		public AuditCount
		{
			requireThat(test, "test").isNotBlank();
			requireThat(assertion, "assertion").isNotBlank();
			requireThat(harness, "harness").isNotNull();
			requireThat(audited, "audited").isNotNegative();
			requireThat(candidates, "candidates").isPositive().isGreaterThanOrEqualTo(audited, "audited");
		}
	}

	/**
	 * Creates a log.
	 *
	 * @param counts the number of audited trials of each assertion and harness that has one
	 * @param entries every disagreement, in the order the audits found them
	 * @throws NullPointerException if any argument or element is null
	 * @throws IllegalArgumentException if two counts name one assertion and harness, or the entries' identifiers are not
	 *   1, 2, 3 and so on
	 */
	public AuditLog
	{
		counts = List.copyOf(counts);
		entries = List.copyOf(entries);
		for (int i = 0; i < counts.size(); ++i)
		{
			for (int j = i + 1; j < counts.size(); ++j)
			{
				requireThat(counts.get(i).test().equals(counts.get(j).test()) &&
					counts.get(i).assertion().equals(counts.get(j).assertion()) &&
					counts.get(i).harness() == counts.get(j).harness(), "duplicate").
					withContext(counts.get(i), "count").isFalse();
			}
		}
		for (int i = 0; i < entries.size(); ++i)
			requireThat(entries.get(i).id(), "entries[" + i + "].id()").isEqualTo(i + 1);
	}

	/**
	 * Returns the number of trials of an assertion that the xhigh-tier evaluator audited and that one harness's
	 * evaluators decided.
	 *
	 * @param test the identifier of the assertion's prompt test
	 * @param assertion the identifier of the assertion
	 * @param harness the harness whose evaluators decided and audited the trials
	 * @return the number of audited trials, 0 if none
	 * @throws NullPointerException if any argument is null
	 */
	public int audited(String test, String assertion, Harness harness)
	{
		requireThat(test, "test").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(harness, "harness").isNotNull();
		for (AuditCount count : counts)
		{
			if (count.test().equals(test) && count.assertion().equals(assertion) && count.harness() == harness)
				return count.audited();
		}
		return 0;
	}

	/**
	 * Returns the number of trials of an assertion that one harness's evaluators decided in a session, which the audits
	 * could cover.
	 *
	 * @param test the identifier of the assertion's prompt test
	 * @param assertion the identifier of the assertion
	 * @param harness the harness whose evaluators decided the trials
	 * @return the number of candidate trials, 0 if none
	 * @throws NullPointerException if any argument is null
	 */
	public int candidates(String test, String assertion, Harness harness)
	{
		requireThat(test, "test").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(harness, "harness").isNotNull();
		for (AuditCount count : counts)
		{
			if (count.test().equals(test) && count.assertion().equals(assertion) && count.harness() == harness)
				return count.candidates();
		}
		return 0;
	}

	/**
	 * Returns this log with one more trial of an assertion that the audits could cover, whether or not they cover it.
	 *
	 * @param test the identifier of the assertion's prompt test
	 * @param assertion the identifier of the assertion
	 * @param harness the harness whose evaluators decided the trial
	 * @return the log with the candidate counted
	 * @throws NullPointerException if any argument is null
	 */
	public AuditLog withCandidate(String test, String assertion, Harness harness)
	{
		requireThat(test, "test").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		requireThat(harness, "harness").isNotNull();
		List<AuditCount> updated = new ArrayList<>();
		boolean counted = false;
		for (AuditCount count : counts)
		{
			if (count.test().equals(test) && count.assertion().equals(assertion) && count.harness() == harness)
			{
				updated.add(new AuditCount(test, assertion, harness, count.audited(), count.candidates() + 1));
				counted = true;
			}
			else
				updated.add(count);
		}
		if (!counted)
			updated.add(new AuditCount(test, assertion, harness, 0, 1));
		return new AuditLog(updated, entries);
	}

	/**
	 * Returns this log with one more audited trial of an assertion, and with the disagreement that the audit found, if
	 * it found one. The trial's verdict stays as the certified evaluator gave it, whatever the audit's was.
	 *
	 * @param test the identifier of the assertion's prompt test
	 * @param assertion the identifier of the audited assertion
	 * @param harness the harness whose evaluators decided and audited the trial
	 * @param trial a description of the audited trial
	 * @param response the trial's final response
	 * @param certified the verdict that the assertion's certified evaluator gave
	 * @param audit the verdict that the xhigh-tier evaluator gave
	 * @return the log with the audit
	 * @throws NullPointerException if any argument is null
	 */
	public AuditLog withAudit(String test, String assertion, Harness harness, String trial, String response,
		EvaluatorVerdict certified, EvaluatorVerdict audit)
	{
		List<AuditCount> updated = new ArrayList<>();
		boolean counted = false;
		for (AuditCount count : counts)
		{
			if (count.test().equals(test) && count.assertion().equals(assertion) && count.harness() == harness)
			{
				updated.add(new AuditCount(test, assertion, harness, count.audited() + 1,
					Math.max(count.candidates(), count.audited() + 1)));
				counted = true;
			}
			else
				updated.add(count);
		}
		if (!counted)
			updated.add(new AuditCount(test, assertion, harness, 1, 1));
		List<AuditEntry> queue = new ArrayList<>(entries);
		if (certified.verdict() != audit.verdict())
		{
			queue.add(new AuditEntry(queue.size() + 1, test, assertion, harness, trial, response, certified, audit,
				AuditEntry.Status.OPEN, null));
		}
		return new AuditLog(updated, queue);
	}

	/**
	 * Returns the disagreements that the user has not ruled on.
	 *
	 * @return the open entries, in queue order
	 */
	public List<AuditEntry> open()
	{
		return entries.stream().filter(entry -> entry.status() == AuditEntry.Status.OPEN).toList();
	}

	/**
	 * Returns the entry with an identifier.
	 *
	 * @param id the entry's identifier
	 * @return the entry, or empty if the queue holds none with that identifier
	 */
	public Optional<AuditEntry> find(int id)
	{
		return entries.stream().filter(entry -> entry.id() == id).findFirst();
	}

	/**
	 * Returns this log after the user ruled on one entry.
	 *
	 * @param id the identifier of the entry
	 * @param againstCertified {@code true} if the user ruled against the certified evaluator's verdict
	 * @param ruling the user's ruling text
	 * @return the log with the ruled entry
	 * @throws NullPointerException if {@code ruling} is null
	 * @throws IllegalArgumentException if the queue holds no entry with that identifier, or {@code ruling} is blank
	 * @throws IllegalStateException if the user already ruled on the entry
	 */
	public AuditLog ruled(int id, boolean againstCertified, String ruling)
	{
		AuditEntry entry = find(id).orElseThrow(() -> new IllegalArgumentException("No audit entry " + id +
			". The queue holds " + entries.size() + " entries."));
		List<AuditEntry> updated = new ArrayList<>(entries);
		updated.set(id - 1, entry.ruled(againstCertified, ruling));
		return new AuditLog(counts, updated);
	}
}
