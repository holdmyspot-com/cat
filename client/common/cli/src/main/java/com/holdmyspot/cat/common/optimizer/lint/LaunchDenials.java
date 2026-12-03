package com.holdmyspot.cat.common.optimizer.lint;

import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Set;

/**
 * Says what the launch of each kind of development session denies reading.
 */
@FunctionalInterface
public interface LaunchDenials
{
	/**
	 * Returns the locations that the launch of a session of a kind denies the session reading.
	 *
	 * @param kind the kind of session
	 * @return the denied locations; a denied directory covers every file below it
	 * @throws NullPointerException if {@code kind} is null
	 * @throws java.io.UncheckedIOException if the launch's configuration cannot be read
	 */
	Set<Path> deniedReads(DevelopmentSession kind);

	/**
	 * Returns the held-out denials of the launches that a port starts: for each kind of development session, the
	 * port's {@link SessionPort#deniedReads(Part) denied reads} of the development part, which the request of every
	 * such session has. A launch passes them with any other denial, such as the host project's; only the held-out
	 * denials keep held-out content secret, so no other denial covers a held-out location.
	 *
	 * @param sessions the port that launches the sessions
	 * @return the denials
	 * @throws NullPointerException if {@code sessions} is null
	 */
	static LaunchDenials of(SessionPort sessions)
	{
		if (sessions == null)
			throw new NullPointerException("sessions may not be null");
		return kind ->
		{
			if (kind == null)
				throw new NullPointerException("kind may not be null");
			try
			{
				return Set.copyOf(sessions.deniedReads(Part.DEVELOPMENT));
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
		};
	}
}
