package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * What one reading of a sandboxed session's policy lets that session's commands write. A session that CAT starts for
 * it keeps this, so that it can tell which programs those commands could have replaced.
 *
 * @param writeRoots         the absolute folders that the commands may write
 * @param writeDenials       the absolute paths inside the write roots that the commands may not write
 * @param protectedSources   the absolute files or folders, possibly inside the write roots, that the harness keeps the
 *                           commands from changing
 * @param writeUncertainties how the paths that the commands may write can differ from {@code writeRoots} and
 *                           {@code writeDenials}; empty if CAT read all that decides them
 */
public record ParentWrites(List<Path> writeRoots, List<Path> writeDenials, List<Path> protectedSources,
	Set<WriteUncertainty> writeUncertainties)
{
	/**
	 * Creates the writes of one reading.
	 *
	 * @param writeRoots         the absolute folders that the commands may write
	 * @param writeDenials       the absolute paths inside the write roots that the commands may not write
	 * @param protectedSources   the absolute files or folders that the harness keeps the commands from changing
	 * @param writeUncertainties how the paths that the commands may write can differ from {@code writeRoots} and
	 *                           {@code writeDenials}
	 * @throws NullPointerException     if any of the arguments are null, or a collection contains null
	 * @throws IllegalArgumentException if a path is not absolute
	 */
	public ParentWrites
	{
		writeRoots = ParentPolicy.absolutePaths(writeRoots, "writeRoots");
		writeDenials = ParentPolicy.absolutePaths(writeDenials, "writeDenials");
		protectedSources = ParentPolicy.absolutePaths(protectedSources, "protectedSources");
		requireThat(writeUncertainties, "writeUncertainties").isNotNull();
		writeUncertainties = Set.copyOf(writeUncertainties);
	}

	/**
	 * Returns what a reading of a sandboxed session's policy lets that session's commands write.
	 *
	 * @param reading the policy of a sandboxed session
	 * @return the writes
	 * @throws NullPointerException     if {@code reading} is null
	 * @throws IllegalArgumentException if {@code reading} has no sandbox
	 */
	public static ParentWrites of(ParentPolicy reading)
	{
		requireThat(reading, "reading").isNotNull();
		requireThat(reading.sandboxed(), "reading.sandboxed()").isTrue();
		return new ParentWrites(reading.writeRoots(), reading.writeDenials(), reading.protectedSources(),
			reading.writeUncertainties());
	}

	/**
	 * Returns a policy under which a sandboxed session's commands may write what this reading's commands may, for a
	 * check of a program that they could have replaced.
	 *
	 * @return a sandboxed policy with these writes, no read denials and no network access
	 */
	public ParentPolicy asParentPolicy()
	{
		return new ParentPolicy(true, writeRoots, writeDenials, List.of(), List.of(), HostAccess.NONE, false, false,
			protectedSources, writeUncertainties);
	}

	/**
	 * Checks that the commands cannot have changed a program that CAT runs outside their sandbox.
	 *
	 * @param program the absolute path of the program
	 * @throws IOException   if a symbolic link in a path cannot be read, or a path follows more than 40 links
	 * @throws PolicyRefusal if {@link ParentPolicy#requireTrustedDespiteUnreadWrites} refuses the program
	 */
	void requireUnchangeable(Path program) throws IOException, PolicyRefusal
	{
		asParentPolicy().requireTrustedDespiteUnreadWrites(program);
	}
}
