package com.holdmyspot.cat.common.runner.launcher.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.launcher.ParentPolicySource;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Stands in for the sandbox policy source of a harness session whose settings the test sets. Like the Codex
 * request server's source, each reading gives the session's policy as it is now, a thread that has a policy of its
 * own reads that policy, and every reading after the session has ended, or its settings became unusable, fails.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class FakeParentPolicySource implements ParentPolicySource
{
	private final String harnessName;
	private final Map<String, ParentPolicy> threads = new HashMap<>();
	private ParentPolicy session;
	/**
	 * The {@link PolicyRefusal} or {@link IOException} that every reading throws, or {@code null} if readings succeed.
	 */
	private Exception failure;
	/**
	 * The parent's selection of its harness's sandbox.
	 */
	private Map<String, String> selection = Map.of();
	/**
	 * The harness's report that the parent's sandbox failed to start, or empty if it reported none.
	 */
	private Optional<String> sandboxFailure = Optional.empty();
	/**
	 * The policy of the sandbox that would confine the parent's commands whatever its settings say, or empty if it is
	 * the policy that the source reads.
	 */
	private Optional<ParentPolicy> confined = Optional.empty();
	/**
	 * Why the parent's harness cannot give a child the parent's type of sandbox, or empty if it can.
	 */
	private Optional<PolicyRefusal> selectionRefusal = Optional.empty();
	/**
	 * What the source tells the user about the version of the parent's harness, or empty if there is nothing to tell.
	 */
	private Optional<String> versionNotice = Optional.empty();
	/**
	 * Why the parent's version cannot be told, or empty if it can.
	 */
	private Optional<PolicyRefusal> versionRefusal = Optional.empty();
	/**
	 * The differences that readings detected and that the source has not told yet.
	 */
	private final List<String> untoldDifferences = new ArrayList<>();

	/**
	 * Creates a source.
	 *
	 * @param harnessName the name of the session's harness
	 * @param session     the policy that the session's settings give the commands of its threads that have none of
	 *                    their own
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harnessName} is blank
	 */
	public FakeParentPolicySource(String harnessName, ParentPolicy session)
	{
		requireThat(harnessName, "harnessName").isNotBlank();
		requireThat(session, "session").isNotNull();
		this.harnessName = harnessName;
		this.session = session;
	}

	/**
	 * Changes the session's settings so that later readings give a policy.
	 *
	 * @param policy the policy
	 * @throws NullPointerException if {@code policy} is null
	 */
	public void allow(ParentPolicy policy)
	{
		requireThat(policy, "policy").isNotNull();
		synchronized (this)
		{
			session = policy;
		}
	}

	/**
	 * Gives one thread of the session a policy of its own.
	 *
	 * @param thread the thread's identifier
	 * @param policy the thread's policy, which gives no more than the session's
	 * @throws NullPointerException if any of the arguments are null
	 */
	public void allowThread(String thread, ParentPolicy policy)
	{
		requireThat(thread, "thread").isNotNull();
		requireThat(policy, "policy").isNotNull();
		synchronized (this)
		{
			threads.put(thread, policy);
		}
	}

	/**
	 * Sets the parent's selection of its harness's sandbox.
	 *
	 * @param selection the settings that select the sandbox
	 * @throws NullPointerException if {@code selection} is null
	 */
	public void select(Map<String, String> selection)
	{
		requireThat(selection, "selection").isNotNull();
		synchronized (this)
		{
			this.selection = Map.copyOf(selection);
		}
	}

	/**
	 * Makes the source report the policy of the sandbox that would confine the parent's commands, which a sandbox that
	 * the settings turn off still applies when a command shows that it confines it.
	 *
	 * @param policy the policy
	 * @throws NullPointerException if {@code policy} is null
	 */
	public void confine(ParentPolicy policy)
	{
		requireThat(policy, "policy").isNotNull();
		synchronized (this)
		{
			confined = Optional.of(policy);
		}
	}

	/**
	 * Has the parent's harness refuse to give a child the parent's type of sandbox, as Claude Code's native Windows
	 * sandbox, which CAT cannot reproduce, does.
	 *
	 * @param refusal the refusal
	 * @throws NullPointerException if {@code refusal} is null
	 */
	public void refuseSelection(PolicyRefusal refusal)
	{
		requireThat(refusal, "refusal").isNotNull();
		synchronized (this)
		{
			selectionRefusal = Optional.of(refusal);
		}
	}

	/**
	 * Has the source tell the user something about the version of the parent's harness.
	 *
	 * @param notice what the source tells the user
	 * @throws NullPointerException if {@code notice} is null
	 */
	public void noticeVersion(String notice)
	{
		requireThat(notice, "notice").isNotNull();
		synchronized (this)
		{
			versionNotice = Optional.of(notice);
		}
	}

	/**
	 * Makes the source refuse to tell the version of the parent's harness while it still reads the policy.
	 *
	 * @param refusal the refusal
	 * @throws NullPointerException if {@code refusal} is null
	 */
	public void refuseVersionNotice(PolicyRefusal refusal)
	{
		requireThat(refusal, "refusal").isNotNull();
		synchronized (this)
		{
			versionRefusal = Optional.of(refusal);
		}
	}

	/**
	 * Has the parent's harness report that its sandbox failed to start.
	 *
	 * @param report the harness's report
	 * @throws NullPointerException if {@code report} is null
	 */
	public void failSandbox(String report)
	{
		requireThat(report, "report").isNotNull();
		synchronized (this)
		{
			sandboxFailure = Optional.of(report);
		}
	}

	/**
	 * Makes every later reading refused, as it is once the session's harness process has ended or its settings cannot
	 * be parsed.
	 *
	 * @param refusal the refusal
	 * @throws NullPointerException if {@code refusal} is null
	 */
	public void refuse(PolicyRefusal refusal)
	{
		requireThat(refusal, "refusal").isNotNull();
		synchronized (this)
		{
			failure = refusal;
		}
	}

	/**
	 * Makes every later reading fail to read the session's settings, as it does once a settings file cannot be read.
	 *
	 * @param failure the failure
	 * @throws NullPointerException if {@code failure} is null
	 */
	public void failReading(IOException failure)
	{
		requireThat(failure, "failure").isNotNull();
		synchronized (this)
		{
			this.failure = failure;
		}
	}

	@Override
	public String harnessName()
	{
		return harnessName;
	}

	@Override
	public String permissionEntries(List<Path> writes, Set<String> hosts)
	{
		requireThat(writes, "writes").isNotNull();
		requireThat(hosts, "hosts").isNotNull();
		if (writes.isEmpty() && hosts.isEmpty())
			throw new IllegalArgumentException("writes and hosts may not both be empty");
		List<String> additions = new ArrayList<>();
		if (!writes.isEmpty())
			additions.add(quoted(writes.stream().map(Path::toString).toList()) + " to the writes");
		if (!hosts.isEmpty())
			additions.add(quoted(new TreeSet<>(hosts)) + " to the hosts");
		return "add " + String.join(" and ", additions) + " in the settings of " + harnessName;
	}

	/**
	 * Quotes values.
	 *
	 * @param values the values
	 * @return the quoted values, separated by commas
	 */
	private static String quoted(Iterable<String> values)
	{
		List<String> quoted = new ArrayList<>();
		for (String value : values)
			quoted.add("\"" + value + "\"");
		return String.join(", ", quoted);
	}

	@Override
	public ParentPolicy read(Optional<String> askingThread) throws IOException, PolicyRefusal
	{
		requireThat(askingThread, "askingThread").isNotNull();
		synchronized (this)
		{
			if (failure instanceof PolicyRefusal refusal)
				throw refusal;
			if (failure instanceof IOException e)
				throw e;
			return askingThread.map(threads::get).orElse(session);
		}
	}

	@Override
	public List<ParentPolicy> confinedReadings(Optional<String> askingThread) throws IOException, PolicyRefusal
	{
		requireThat(askingThread, "askingThread").isNotNull();
		synchronized (this)
		{
			if (confined.isPresent())
			{
				read(askingThread);
				return List.of(confined.get());
			}
		}
		return readings(askingThread);
	}

	@Override
	public Map<String, String> sandboxSelection(Optional<String> askingThread) throws PolicyRefusal
	{
		requireThat(askingThread, "askingThread").isNotNull();
		synchronized (this)
		{
			if (selectionRefusal.isPresent())
				throw selectionRefusal.get();
			return selection;
		}
	}

	@Override
	public Optional<String> versionNotice() throws PolicyRefusal
	{
		synchronized (this)
		{
			if (versionRefusal.isPresent())
				throw versionRefusal.get();
			return versionNotice;
		}
	}

	/**
	 * Has a reading of the policy detect a difference between the session and the facts that it is read by.
	 *
	 * @param message what the source tells the user about the difference
	 * @throws NullPointerException if {@code message} is null
	 */
	public void detectDifference(String message)
	{
		requireThat(message, "message").isNotNull();
		synchronized (this)
		{
			untoldDifferences.add(message);
		}
	}

	@Override
	public List<String> laterVersionDifferences()
	{
		synchronized (this)
		{
			List<String> differences = List.copyOf(untoldDifferences);
			untoldDifferences.clear();
			return differences;
		}
	}

	@Override
	public Optional<String> sandboxFailure()
	{
		synchronized (this)
		{
			return sandboxFailure;
		}
	}
}
