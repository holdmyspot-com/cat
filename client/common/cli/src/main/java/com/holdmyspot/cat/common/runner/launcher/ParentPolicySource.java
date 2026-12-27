package com.holdmyspot.cat.common.runner.launcher;

import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads the sandbox policy of the harness session that a request server serves, from that harness's own settings
 * and command line.
 * <p>
 * <b>Thread Safety:</b> Implementations must be thread-safe.
 */
public interface ParentPolicySource
{
	/**
	 * Returns the name of the session's harness as its user knows it, which refusals name.
	 *
	 * @return a product name such as "Claude Code"
	 */
	String harnessName();

	/**
	 * Returns the entries that the user adds to the harness's settings so that the session's sandbox lets its commands
	 * write some paths and reach some hosts, which a refusal quotes.
	 *
	 * @param writes the absolute paths that the commands may not write, or none
	 * @param hosts  the hosts that the commands may not reach, or none
	 * @return an instruction that starts with {@code add} and has no final period, which names each setting and
	 *         quotes each path and host that goes into it
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if both {@code writes} and {@code hosts} are empty
	 */
	String permissionEntries(List<Path> writes, Set<String> hosts);

	/**
	 * Reads the sandbox policy that the session gives the commands of one of its threads, as it is now.
	 *
	 * @param askingThread the identifier that the harness gives the thread that asks, as its request names it, or
	 *                     empty for the session's main thread. An identifier that names no thread of the session
	 *                     gives the main thread's policy, as does any identifier in a harness whose threads share
	 *                     the session's policy.
	 * @return the policy
	 * @throws NullPointerException if {@code askingThread} is null
	 * @throws IOException          if a source of the policy cannot be read
	 * @throws PolicyRefusal        if the policy cannot be established safely
	 */
	ParentPolicy read(Optional<String> askingThread) throws IOException, PolicyRefusal;

	/**
	 * Reads the individual authenticated policies that determine the current bound. A source that keeps its own
	 * snapshots includes them before intersection, so a trust check can see every write grant.
	 *
	 * @param askingThread the request's thread identifier, or empty for the main thread
	 * @return the authenticated readings, including the current policy
	 * @throws IOException if a source of the policy cannot be read
	 * @throws PolicyRefusal if the policy cannot be established safely
	 */
	default List<ParentPolicy> readings(Optional<String> askingThread) throws IOException, PolicyRefusal
	{
		return List.of(read(askingThread));
	}

	/**
	 * Reads the policy of the sandbox that confines the parent's commands when a command shows that a sandbox confines
	 * it, whatever the settings say about turning the sandbox on: what its harness's sandbox lets the parent's commands
	 * do once it runs. Each reading is checked as {@link #readings(Optional)} checks its own, and reads the settings
	 * files that the parent's commands must not be able to write. By default it is {@link #readings(Optional)}, for a
	 * harness whose settings decide alone whether the sandbox runs.
	 *
	 * @param askingThread the identifier that the parent's harness gives the thread that asks for the child, or empty
	 *                     for the parent's main thread
	 * @return the readings, before intersection; a reading without a sandbox says that the harness runs no sandbox on
	 *   the parent's platform
	 * @throws NullPointerException if {@code askingThread} is null
	 * @throws IOException          if a file that holds the policy cannot be read
	 * @throws PolicyRefusal        if the policy cannot be read safely, or lets the parent's commands write a file
	 *                              that it is read from
	 */
	default List<ParentPolicy> confinedReadings(Optional<String> askingThread) throws IOException, PolicyRefusal
	{
		return readings(askingThread);
	}

	/**
	 * Reads the session's settings that select which of its harness's sandbox implementations runs its commands, so
	 * that a child in the same harness runs in the same one. A harness that has a single sandbox on the platform
	 * selects none.
	 *
	 * @param askingThread the identifier that the harness gives the thread that asks, or empty for the session's main
	 *                     thread
	 * @return the settings, by dotted setting name, as the harness applies them to the session; empty if none
	 * @throws NullPointerException if {@code askingThread} is null
	 * @throws IOException          if a source of the settings cannot be read
	 * @throws PolicyRefusal        if the settings cannot be established safely
	 */
	default Map<String, String> sandboxSelection(Optional<String> askingThread) throws IOException, PolicyRefusal
	{
		return Map.of();
	}

	/**
	 * Returns why prompt optimization cannot run from the session while its commands run without a sandbox: the cause,
	 * the setting that turns the sandbox on and that a new session is needed.
	 *
	 * @return the message
	 */
	default String sandboxAbsence()
	{
		return "Prompt optimization needs a sandbox, and this " + harnessName() + " session runs its commands " +
			"without one. Trials run in the same type of sandbox as the session that starts them, so that a trial " +
			"cannot read the held-out test cases or change files outside its workspace. Turn on " + harnessName() +
			"'s sandbox, then start a new session.";
	}

	/**
	 * Returns what CAT tells the user about the version of the harness that runs the parent session, such as that CAT
	 * has not scanned that version. By default there is nothing to tell.
	 *
	 * @return the notice, or empty if there is nothing to tell
	 * @throws IOException   if the session's sources cannot be read
	 * @throws PolicyRefusal if the session cannot be identified
	 */
	default Optional<String> versionNotice() throws IOException, PolicyRefusal
	{
		return Optional.empty();
	}

	/**
	 * Returns what CAT has yet to tell the user about the differences that readings of the policy detected between the
	 * session and the facts that CAT reads it by, such as a difference that a settings edit made after the session
	 * started. Each difference is returned once, and a difference that {@link #versionNotice()} named is not returned.
	 * By default there is none.
	 *
	 * @return one message for each such difference, in the order that the readings first detected them
	 */
	default List<String> laterVersionDifferences()
	{
		return List.of();
	}

	/**
	 * Returns the harness's report that the session's sandbox failed to start, which leaves its commands without one,
	 * as a message that quotes the report and says how to fix it.
	 *
	 * @return the message, or empty if the harness reported no such failure
	 * @throws IOException if the harness's record of the session cannot be read
	 */
	default Optional<String> sandboxFailure() throws IOException
	{
		return Optional.empty();
	}

	/**
	 * Returns a refusal with the fix that this session's harness gives for the path that it refuses, such as a folder
	 * whose writes CAT's install denies in the harness's settings, which the user restores by installing CAT again.
	 * By default, the refusal is returned unchanged.
	 *
	 * @param refusal the refusal
	 * @return the refusal, with the harness's fix when it has one for that path
	 * @throws NullPointerException if {@code refusal} is null
	 * @throws IOException          if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 */
	default PolicyRefusal explain(PolicyRefusal refusal) throws IOException
	{
		return refusal;
	}
}
