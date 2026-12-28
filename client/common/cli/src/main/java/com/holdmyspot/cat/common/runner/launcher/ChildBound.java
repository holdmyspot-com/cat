package com.holdmyspot.cat.common.runner.launcher;

import com.holdmyspot.cat.common.runner.policy.ChildNeeds;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.MissingPermissionsException;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Computes the policy that bounds a child session: the child gets what it needs and no more than the policy of its
 * parent, the harness session that asks for it, allows. A launch whose child needs more is refused with the settings
 * that would allow it.
 * <p>
 * A bound reads the parent's policy for each launch. A {@link #snapshot(Path) snapshot} also bounds every later launch
 * by the policy that the parent had when the snapshot was taken, so that a change of the parent's settings after it
 * can narrow a child but never widen it.
 * <p>
 * <b>Thread Safety:</b> This class is immutable; it is thread-safe if its sources are.
 */
public final class ChildBound
{
	private final ParentPolicySource parent;
	/**
	 * The original policy readings, kept so trust checks can detect a write grant from any snapshot.
	 */
	private final List<ParentPolicy> snapshots;
	/**
	 * The absolute paths that a reading of the parent's policy must keep the parent's commands from writing.
	 */
	private final List<Path> trusted;
	/**
	 * The fix that a refusal names for a trusted path, for each path that has one of its own.
	 */
	private final Map<Path, String> fixes;

	/**
	 * Creates a bound that reads the parent's policy for each launch.
	 *
	 * @param parent reads the policy of the parent session
	 * @throws NullPointerException if any of the arguments are null
	 */
	public ChildBound(ParentPolicySource parent)
	{
		this(parent, List.of(), List.of(), Map.of());
	}

	/**
	 * Creates a bound.
	 *
	 * @param parent   reads the policy of the parent session
	 * @param snapshots the original policy readings
	 * @param trusted  the absolute paths that a reading of the parent's policy must keep the parent's commands from
	 *                 writing
	 * @param fixes    the fix that a refusal names for a trusted path, for each path that has one of its own
	 * @throws NullPointerException if any of the arguments are null
	 */
	private ChildBound(ParentPolicySource parent, List<ParentPolicy> snapshots, List<Path> trusted,
		Map<Path, String> fixes)
	{
		requireThat(parent, "parent").isNotNull();
		requireThat(trusted, "trusted").isNotNull();
		this.parent = parent;
		this.snapshots = List.copyOf(snapshots);
		this.trusted = List.copyOf(trusted);
		this.fixes = Map.copyOf(fixes);
	}

	/**
	 * Reads the parent's policy now and returns a bound that this reading narrows. The returned bound refuses every
	 * reading, this one included, that lets the parent's commands write {@code trusted} or a folder that holds a
	 * symbolic link among its names: CAT reads that path outside the parent's sandbox, and the commands could otherwise
	 * change what CAT reads there to widen a child. A reading that says the commands may write more than CAT read is
	 * refused too, unless its protected sources hold the path and each such folder.
	 *
	 * @param trusted the absolute path of a file or folder that the parent's commands must not be able to write
	 * @return the bound
	 * @throws NullPointerException     if {@code trusted} is null
	 * @throws IllegalArgumentException if {@code trusted} is not absolute
	 * @throws SessionRefusedException  if the parent's policy cannot be read safely; the message says how to fix it
	 */
	public ChildBound snapshot(Path trusted) throws SessionRefusedException
	{
		return snapshot(trusted, Optional.empty());
	}

	/**
	 * Reads the parent's policy now, as {@link #snapshot(Path)} does, but a refusal for {@code trusted} names
	 * {@code fix}.
	 *
	 * @param trusted the absolute path of a file or folder that the parent's commands must not be able to write
	 * @param fix     what the user does when the parent's commands may write {@code trusted}, as one or more sentences
	 *                without the last one's final period
	 * @return the bound
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code trusted} is not absolute or {@code fix} is blank
	 * @throws SessionRefusedException  if the parent's policy cannot be read safely; the message says how to fix it
	 */
	public ChildBound snapshot(Path trusted, String fix) throws SessionRefusedException
	{
		requireThat(fix, "fix").isNotBlank();
		return snapshot(trusted, Optional.of(fix));
	}

	/**
	 * Reads the parent's policy now and returns the bound that this reading narrows.
	 *
	 * @param trusted the absolute path of a file or folder that the parent's commands must not be able to write
	 * @param fix     the fix that a refusal for {@code trusted} names, or empty for the usual one
	 * @return the bound
	 * @throws SessionRefusedException if the parent's policy cannot be read safely
	 */
	private ChildBound snapshot(Path trusted, Optional<String> fix) throws SessionRefusedException
	{
		requireThat(trusted, "trusted").isNotNull();
		if (!trusted.isAbsolute())
			throw new IllegalArgumentException("trusted must be absolute: " + trusted);
		List<Path> allTrusted = new ArrayList<>(this.trusted);
		allTrusted.add(trusted);
		Map<Path, String> allFixes = new HashMap<>(fixes);
		fix.ifPresent(value -> allFixes.put(trusted, value));
		return new ChildBound(parent, readPolicies(allTrusted, allFixes, Optional.empty()), allTrusted, allFixes);
	}

	/**
	 * Reads the parent's policy now, as {@link #bound} reads it: narrowed to the snapshots, and refused as
	 * {@link #snapshot(Path)} describes for each trusted path.
	 *
	 * @param askingThread the identifier that the parent's harness gives the thread that asks for the child, or
	 *                     empty for the parent's main thread
	 * @return the policy
	 * @throws NullPointerException    if {@code askingThread} is null
	 * @throws SessionRefusedException if the parent's policy cannot be read safely; the message says how to fix it
	 */
	public ParentPolicy parentPolicy(Optional<String> askingThread) throws SessionRefusedException
	{
		requireThat(askingThread, "askingThread").isNotNull();
		return intersect(readPolicies(trusted, fixes, askingThread));
	}

	/**
	 * Reads the parent's policy now, as {@link #parentPolicy(Optional)} reads it, but returns each reading separately:
	 * the snapshots and the current reading, each refused as {@link #snapshot(Path)} describes for each trusted path.
	 *
	 * @param askingThread the identifier that the parent's harness gives the thread that asks for the policy, or empty
	 *                     for the parent's main thread
	 * @return the readings, before intersection
	 * @throws NullPointerException    if {@code askingThread} is null
	 * @throws SessionRefusedException if the parent's policy cannot be read safely; the message says how to fix it
	 */
	public List<ParentPolicy> readings(Optional<String> askingThread) throws SessionRefusedException
	{
		requireThat(askingThread, "askingThread").isNotNull();
		return readPolicies(trusted, fixes, askingThread);
	}

	/**
	 * Reads the parent's policy now, as {@link #readings(Optional)} does, but lets the probe of the command that asks
	 * decide whether a sandbox confines the parent, as {@link #parentPolicy(Optional, Optional)} does.
	 *
	 * @param askingThread the identifier that the parent's harness gives the thread that asks, or empty for the
	 *                     parent's main thread
	 * @param probe        the outcome of the probe that the asking command ran, or empty if it ran none whose outcome
	 *                     counts
	 * @return the readings, before intersection
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the parent's policy cannot be read safely; the message says how to fix it
	 */
	public List<ParentPolicy> readings(Optional<String> askingThread, Optional<CommandProbe> probe)
		throws SessionRefusedException
	{
		requireThat(askingThread, "askingThread").isNotNull();
		requireThat(probe, "probe").isNotNull();
		return policies(askingThread, probe);
	}

	/**
	 * Returns the narrowed owner policy after verifying a source against each authenticated reading separately.
	 *
	 * @param askingThread the requesting thread, or empty for the parent's main thread
	 * @param check verifies trust before the policy can be used outside the owner's sandbox
	 * @return the narrowed policy
	 * @throws IOException if trust or the owner policy cannot be established
	 */
	public ParentPolicy parentPolicy(Optional<String> askingThread, PolicyCheck check) throws IOException
	{
		return parentPolicy(askingThread, Optional.empty(), check);
	}

	/**
	 * Reads the parent's policy now, as {@link #parentPolicy(Optional)} does, but lets the probe of the command that
	 * asks decide whether a sandbox confines the parent, as {@link #bound(String, Path, List, ExtraPermissions,
	 * Optional, Optional, ChildNeedsSource, PolicyCheck)} describes.
	 *
	 * @param askingThread the identifier that the parent's harness gives the thread that asks, or empty for the
	 *                     parent's main thread
	 * @param probe        the outcome of the probe that the asking command ran, or empty if it ran none whose outcome
	 *                     counts
	 * @return the policy
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the parent's policy cannot be read safely; the message says how to fix it
	 */
	public ParentPolicy parentPolicy(Optional<String> askingThread, Optional<CommandProbe> probe)
		throws SessionRefusedException
	{
		requireThat(askingThread, "askingThread").isNotNull();
		requireThat(probe, "probe").isNotNull();
		return intersect(policies(askingThread, probe));
	}

	/**
	 * Returns the narrowed owner policy after verifying a source against each authenticated reading separately, with
	 * the probe of the command that asks deciding whether a sandbox confines the parent.
	 *
	 * @param askingThread the requesting thread, or empty for the parent's main thread
	 * @param probe        the outcome of the probe that the asking command ran, or empty if it ran none whose outcome
	 *                     counts
	 * @param check        verifies trust before the policy can be used outside the owner's sandbox
	 * @return the narrowed policy
	 * @throws IOException if trust or the owner policy cannot be established
	 */
	public ParentPolicy parentPolicy(Optional<String> askingThread, Optional<CommandProbe> probe, PolicyCheck check)
		throws IOException
	{
		requireThat(askingThread, "askingThread").isNotNull();
		requireThat(probe, "probe").isNotNull();
		requireThat(check, "check").isNotNull();
		List<ParentPolicy> policies = policies(askingThread, probe);
		try
		{
			check.requireTrusted(policies);
		}
		catch (PolicyRefusal e)
		{
			throw refused(e);
		}
		return intersect(policies);
	}

	/**
	 * Returns the policy that bounds a child.
	 *
	 * @param harness       the child's harness identifier
	 * @param resultsFolder the folder that holds the child's nested session
	 * @param deniedReads   the absolute paths that the launch denies the child
	 * @param extra         the writes and hosts that the child's commands need beyond what its harness needs
	 * @param askingThread  the identifier that the parent's harness gives the thread that asks for the child, or
	 *                      empty for the parent's main thread
	 * @param needs         says what the child needs
	 * @return the bound
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code harness} is blank
	 * @throws SessionRefusedException  if the parent's policy cannot be read safely, or does not allow what the child
	 *                                  needs; the message names the settings that would allow it
	 * @throws IOException              if what the child needs cannot be determined
	 */
	public ChildPolicy bound(String harness, Path resultsFolder, List<Path> deniedReads, ExtraPermissions extra,
		Optional<String> askingThread, ChildNeedsSource needs) throws IOException
	{
		return bound(harness, resultsFolder, deniedReads, extra, askingThread, needs, _ ->
		{
			// This needs source does not execute an installed peer.
		});
	}

	/**
	 * Bounds the child after checking every observed owner policy against the source of its needs.
	 *
	 * @param harness the child's harness identifier
	 * @param resultsFolder the folder that holds the child's nested session
	 * @param deniedReads the absolute paths the launch denies the child
	 * @param extra the writes and hosts the child's commands need beyond what its harness needs
	 * @param askingThread the requesting thread, or empty for the parent's main thread
	 * @param needs says what the child needs
	 * @param check verifies trust before reading the child's needs
	 * @return the bound
	 * @throws IOException if trust or needs cannot be determined, or if the parent refuses the launch
	 */
	public ChildPolicy bound(String harness, Path resultsFolder, List<Path> deniedReads, ExtraPermissions extra,
		Optional<String> askingThread, ChildNeedsSource needs, PolicyCheck check) throws IOException
	{
		return bound(harness, resultsFolder, deniedReads, extra, askingThread, Optional.empty(), needs, check);
	}

	/**
	 * Bounds the child after checking every observed owner policy against the source of its needs, with the probe of
	 * the command that asks for the child deciding whether a sandbox confines the parent.
	 * <p>
	 * The probe counts only where every reading of the policy that would confine the parent's commands keeps them from
	 * writing the probe's folder, and, for a command that wrote its file, where every such reading holds every path
	 * that the commands may write; otherwise it proves nothing, and the parent's policy decides as it does without a
	 * probe. Where it counts, a command that wrote its file runs unconfined, and the child gets no sandbox, as the child
	 * of a parent without one does; a command that could not write it runs in the parent's sandbox, and the child gets
	 * that sandbox, bounded by the snapshots and the readings of the policy that confines the parent's commands, whatever
	 * the parent's settings say about turning the sandbox on.
	 *
	 * @param harness       the child's harness identifier
	 * @param resultsFolder the folder that holds the child's nested session
	 * @param deniedReads   the absolute paths the launch denies the child
	 * @param extra         the writes and hosts the child's commands need beyond what its harness needs
	 * @param askingThread  the requesting thread, or empty for the parent's main thread
	 * @param probe         the outcome of the probe that the asking command ran, or empty if it ran none whose outcome
	 *                      counts
	 * @param needs         says what the child needs
	 * @param check         verifies trust before reading the child's needs
	 * @return the bound
	 * @throws IOException if trust or needs cannot be determined, or if the parent refuses the launch
	 */
	public ChildPolicy bound(String harness, Path resultsFolder, List<Path> deniedReads, ExtraPermissions extra,
		Optional<String> askingThread, Optional<CommandProbe> probe, ChildNeedsSource needs, PolicyCheck check)
		throws IOException
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(resultsFolder, "resultsFolder").isNotNull();
		requireThat(deniedReads, "deniedReads").isNotNull();
		requireThat(extra, "extra").isNotNull();
		requireThat(askingThread, "askingThread").isNotNull();
		requireThat(probe, "probe").isNotNull();
		requireThat(needs, "needs").isNotNull();
		requireThat(check, "check").isNotNull();
		List<ParentPolicy> policies = policies(askingThread, probe);
		ParentPolicy policy;
		try
		{
			check.requireTrusted(policies);
			policy = intersect(policies);
		}
		catch (PolicyRefusal e)
		{
			throw refused(e);
		}
		try
		{
			ChildNeeds childNeeds = needs.needs(harness, resultsFolder, deniedReads, policy, policies);
			ChildPolicy child = ChildPolicy.intersect(policy, childNeeds.with(extra));
			// The child gets the same type of sandbox as its parent
			if (!policy.sandboxed())
				return child.unsandboxed();
			return child.withSandboxSelection(parent.sandboxSelection(askingThread)).
				withParentWrites(policies.stream().filter(ParentPolicy::sandboxed).map(ParentWrites::of).distinct().
					toList());
		}
		catch (PolicyRefusal e)
		{
			throw refused(e);
		}
		catch (MissingPermissionsException e)
		{
			// No entry gives the child a write from write roots that the parent may be unable to write
			boolean unreadPolicy = !e.writes().isEmpty() &&
				policy.writeUncertainties().contains(WriteUncertainty.MAY_WRITE_LESS);
			List<Path> addableWrites = e.writes();
			if (unreadPolicy)
				addableWrites = List.of();
			String entries = "";
			if (!addableWrites.isEmpty() || !e.hosts().isEmpty())
				entries = parent.permissionEntries(addableWrites, e.hosts());
			String message;
			if (unreadPolicy)
				message = e.messageForUnreadPolicy(parent.harnessName(), entries);
			else
				message = e.messageFor(parent.harnessName(), entries);
			throw new SessionRefusedException(message, e);
		}
	}

	/**
	 * Returns why the parent cannot run prompt optimization, which requires a sandbox: its harness's message for a
	 * session without a sandbox, or, for a session whose settings turn the sandbox on, its harness's report that the
	 * sandbox failed to start.
	 *
	 * @param askingThread the identifier that the parent's harness gives the thread that asks, or empty for the
	 *                     parent's main thread
	 * @return the reason, or empty if every reading of the parent's policy, its snapshots' and the current one, says
	 *   that a sandbox confines its commands, and its harness reports no failure of that sandbox
	 * @throws NullPointerException    if {@code askingThread} is null
	 * @throws SessionRefusedException if the parent's policy cannot be read safely; the message says how to fix it
	 */
	public Optional<String> sandboxRefusal(Optional<String> askingThread) throws SessionRefusedException
	{
		return sandboxRefusal(askingThread, Optional.empty());
	}

	/**
	 * Returns why the parent cannot run prompt optimization, which requires a sandbox, as
	 * {@link #sandboxRefusal(Optional)} does, but with the probe of the command that asks deciding whether a sandbox
	 * confines the parent where it counts: a command that wrote its probe file runs without a sandbox, and one that
	 * could not runs in the sandbox whose policy {@link ParentPolicySource#confinedReadings(Optional)} reads.
	 *
	 * @param askingThread the identifier that the parent's harness gives the thread that asks, or empty for the
	 *                     parent's main thread
	 * @param probe        the outcome of the probe that the asking command ran, or empty if it ran none whose outcome
	 *                     counts
	 * @return the reason, or empty if a sandbox confines the parent's commands, its harness can give a child the same
	 *   type of sandbox, and its harness reports no failure of that sandbox
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the parent's policy cannot be read safely, or its harness cannot give a child
	 *                                 the same type of sandbox; the message says how to fix it
	 */
	public Optional<String> sandboxRefusal(Optional<String> askingThread, Optional<CommandProbe> probe)
		throws SessionRefusedException
	{
		requireThat(askingThread, "askingThread").isNotNull();
		requireThat(probe, "probe").isNotNull();
		Optional<List<ParentPolicy>> tested = tested(askingThread, probe);
		List<ParentPolicy> readings;
		if (tested.isPresent())
			readings = checked(tested.get(), trusted, fixes);
		else
		{
			// A snapshot keeps the bound sandboxed after the parent loses its sandbox, while the parent's own commands, the
			// optimizer's among them, run without one as soon as any reading says so
			readings = readings(askingThread);
		}
		for (ParentPolicy reading : readings)
		{
			if (!reading.sandboxed())
				return Optional.of(parent.sandboxAbsence());
		}
		try
		{
			// Each trial gets this selection, so a harness that cannot give it refuses the optimizer before its first one
			parent.sandboxSelection(askingThread);
			return parent.sandboxFailure();
		}
		catch (PolicyRefusal e)
		{
			throw refused(e);
		}
		catch (IOException e)
		{
			throw new SessionRefusedException(unreadablePolicy(parent.harnessName(), e), e);
		}
	}

	/**
	 * Returns the reason for refusing a launch whose parent's policy cannot be read.
	 *
	 * @param harnessName the name of the parent's harness as its user knows it
	 * @param failure     the failure to read the policy
	 * @return the reason
	 */
	public static String unreadablePolicy(String harnessName, IOException failure)
	{
		return "CAT cannot start the session: it cannot read this " + harnessName + " session's sandbox policy: " +
			failure.getMessage();
	}

	/**
	 * Reads the parent's policy, checks the paths it must protect and appends the reading to the existing snapshots.
	 *
	 * @param trustedPaths the absolute paths that the reading must keep the parent's commands from writing
	 * @param trustedFixes the fix that a refusal names for a trusted path, for each path that has one of its own
	 * @param askingThread the thread whose policy is read, or empty for the parent's main thread
	 * @return the snapshot readings and the current reading
	 * @throws SessionRefusedException if the policy cannot be read safely
	 */
	private List<ParentPolicy> readPolicies(List<Path> trustedPaths, Map<Path, String> trustedFixes,
		Optional<String> askingThread)
		throws SessionRefusedException
	{
		List<ParentPolicy> policies = new ArrayList<>(snapshots);
		try
		{
			List<ParentPolicy> current = parent.readings(askingThread);
			if (current.isEmpty())
				throw new IOException("No authenticated owner policy was available");
			for (ParentPolicy policy : current)
				policies.add(ParentPolicy.UNSANDBOXED.intersect(policy));
		}
		catch (PolicyRefusal e)
		{
			throw refused(e);
		}
		catch (IOException e)
		{
			throw new SessionRefusedException(unreadablePolicy(parent.harnessName(), e), e);
		}
		return checked(policies, trustedPaths, trustedFixes);
	}

	/**
	 * Checks that each reading of the parent's policy keeps the parent's commands from changing what CAT reads in the
	 * trusted paths, as {@link #snapshot(Path)} describes.
	 *
	 * @param policies     the readings
	 * @param trustedPaths the absolute paths that each reading must keep the parent's commands from writing
	 * @param trustedFixes the fix that a refusal names for a trusted path, for each path that has one of its own
	 * @return {@code policies}
	 * @throws SessionRefusedException if a reading may let the commands change what CAT reads in a trusted path, or a
	 *                                 path cannot be resolved
	 */
	private List<ParentPolicy> checked(List<ParentPolicy> policies, List<Path> trustedPaths,
		Map<Path, String> trustedFixes) throws SessionRefusedException
	{
		try
		{
			for (ParentPolicy policy : policies)
			{
				for (Path path : trustedPaths)
				{
					String fix = trustedFixes.get(path);
					// Without this first check, a refusal for a write that CAT read would lose the caller's fix
					if (fix != null)
						policy.requireTrusted(path, fix);
					policy.requireTrustedDespiteUnreadWrites(path);
				}
			}
			return List.copyOf(policies);
		}
		catch (PolicyRefusal e)
		{
			throw refused(e);
		}
		catch (IOException e)
		{
			throw new SessionRefusedException(unreadablePolicy(parent.harnessName(), e), e);
		}
	}

	/**
	 * Returns the readings of the parent's policy that bound a child, with the probe of the asking command deciding
	 * whether a sandbox confines the parent where it counts.
	 *
	 * @param askingThread the thread whose policy is read, or empty for the parent's main thread
	 * @param probe        the outcome of the asking command's probe, or empty if it ran none whose outcome counts
	 * @return the readings: only {@link ParentPolicy#UNSANDBOXED} for a command that wrote its probe file, the
	 *   snapshots and the confined readings for one that could not, and otherwise the snapshots and the current
	 *   reading
	 * @throws SessionRefusedException if the policy cannot be read safely
	 */
	private List<ParentPolicy> policies(Optional<String> askingThread, Optional<CommandProbe> probe)
		throws SessionRefusedException
	{
		Optional<List<ParentPolicy>> tested = tested(askingThread, probe);
		if (tested.isEmpty())
			return readPolicies(trusted, fixes, askingThread);
		if (probe.orElseThrow().written())
			return tested.get();
		List<ParentPolicy> policies = new ArrayList<>(snapshots);
		policies.addAll(tested.get());
		return checked(policies, trusted, fixes);
	}

	/**
	 * Returns what the probe of the command that asks shows of the sandbox that confines the parent's commands. The
	 * probe counts only where every reading of the policy that would confine those commands keeps them from writing
	 * the probe's folder, and from writing a folder that holds a symbolic link on the way to it, so that a command that
	 * wrote its file there runs without that sandbox. A command that wrote its file proves nothing where a reading says
	 * that the sandbox may let commands write more than CAT read.
	 *
	 * @param askingThread the thread whose policy is read, or empty for the parent's main thread
	 * @param probe        the outcome of the asking command's probe, or empty if it ran none whose outcome counts
	 * @return empty if there is no probe or it proves nothing; only {@link ParentPolicy#UNSANDBOXED} if the command
	 *   wrote its file; otherwise the readings of the policy that confines the parent's commands
	 * @throws SessionRefusedException if the command could not write its file and the policy that confines it cannot be
	 *                                 read safely
	 */
	private Optional<List<ParentPolicy>> tested(Optional<String> askingThread, Optional<CommandProbe> probe)
		throws SessionRefusedException
	{
		if (probe.isEmpty())
			return Optional.empty();
		CommandProbe outcome = probe.get();
		List<ParentPolicy> confined = new ArrayList<>();
		try
		{
			for (ParentPolicy reading : parent.confinedReadings(askingThread))
				confined.add(ParentPolicy.UNSANDBOXED.intersect(reading));
			if (confined.isEmpty())
				throw new IOException("No authenticated owner policy was available");
			for (ParentPolicy reading : confined)
			{
				// A policy without a sandbox lets the commands write every folder. Commands that can redirect the folder's
				// path can make the probe file be read from a folder other than the one that the policy judges
				if (reading.mayWrite(outcome.folder()) || reading.mayRedirect(outcome.folder()))
					return Optional.empty();
				// A sandbox that may let the commands write more than CAT read may have let this one write its file
				if (outcome.written() && reading.writeUncertainties().contains(WriteUncertainty.MAY_WRITE_MORE))
					return Optional.empty();
			}
		}
		catch (PolicyRefusal e)
		{
			// Without the confining policy, a written file does not show that the command ran outside a sandbox
			if (outcome.written())
				return Optional.empty();
			throw refused(e);
		}
		catch (IOException e)
		{
			if (outcome.written())
				return Optional.empty();
			throw new SessionRefusedException(unreadablePolicy(parent.harnessName(), e), e);
		}
		if (outcome.written())
			return Optional.of(List.of(ParentPolicy.UNSANDBOXED));
		return Optional.of(List.copyOf(confined));
	}

	/**
	 * Returns the permissions common to all readings of the parent's policy.
	 *
	 * @param policies the individual readings
	 * @return the narrowed policy
	 * @throws SessionRefusedException if a path cannot be resolved
	 */
	private ParentPolicy intersect(List<ParentPolicy> policies) throws SessionRefusedException
	{
		try
		{
			ParentPolicy result = ParentPolicy.UNSANDBOXED;
			for (ParentPolicy policy : policies)
				result = result.intersect(policy);
			return result;
		}
		catch (IOException e)
		{
			throw new SessionRefusedException(unreadablePolicy(parent.harnessName(), e), e);
		}
	}

	/**
	 * Returns the exception that tells the user why the parent's policy refuses a child and how to fix it, with the
	 * fix that the parent's harness gives for the refused path. When the refused path cannot be resolved, the refusal
	 * keeps its own fix.
	 *
	 * @param refusal the refusal
	 * @return the exception
	 */
	private SessionRefusedException refused(PolicyRefusal refusal)
	{
		PolicyRefusal explained;
		try
		{
			explained = parent.explain(refusal);
		}
		catch (IOException _)
		{
			explained = refusal;
		}
		return new SessionRefusedException(explained.messageFor(parent.harnessName()), refusal);
	}

	/**
	 * Validates a source before it runs outside the parent's sandbox.
	 */
	@FunctionalInterface
	public interface PolicyCheck
	{
		/**
		 * Checks the source against every observed parent policy, including the current reading.
		 *
		 * @param policies the individual readings, before intersection
		 * @throws IOException if the source's files cannot be determined
		 * @throws PolicyRefusal if the source is writable under a sandbox policy
		 */
		void requireTrusted(List<ParentPolicy> policies) throws IOException, PolicyRefusal;
	}
}
