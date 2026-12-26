package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Runs the sessions of evaluator selection: the contract author's two jobs and the assertion evaluator's verdicts.
 * Each request is one fresh session.
 */
@FunctionalInterface
public interface SelectionSessions
{
	/**
	 * A session whose place among the sessions of the same request is decided, and that has not run.
	 */
	@FunctionalInterface
	interface Reserved
	{
		/**
		 * Runs the session.
		 *
		 * @return the session's result
		 * @throws IOException          if the session cannot run
		 * @throws InterruptedException if the operation is interrupted
		 */
		SessionResult run() throws IOException, InterruptedException;

		/**
		 * Returns the file that records the session once it completed, so that a run that reads the record again can
		 * be told where it is. The default records no session.
		 *
		 * @return the file, or empty if the session is not recorded
		 */
		default Optional<Path> record()
		{
			return Optional.empty();
		}

		/**
		 * Returns the session that asks the same request once more, after CAT refused this session's answer. It takes
		 * no place among the sessions of the same request, so asking again moves no other session. The default runs the
		 * request again and records nothing.
		 *
		 * @return the session that asks again
		 */
		default Reserved again()
		{
			return this;
		}
	}

	/**
	 * The sessions of one series, of which at most a fixed number run. The series counts the sessions that run in every
	 * run that shares the record of these sessions, and a session that the record already holds counts once, however
	 * often it is read.
	 */
	interface Series
	{
		/**
		 * Indicates whether the series held as many sessions as it may when the selection reached a point of its work, so
		 * that only a session that it held by then could still be reserved. The answer is kept with the record of these
		 * sessions: a run that reaches a point again gets the answer that was given there first, however many sessions
		 * the series holds by then.
		 *
		 * @param point names the point by what the selection had seen there, so that every run that reaches it names it
		 *              alike
		 * @return whether the series was full
		 * @throws NullPointerException     if {@code point} is null
		 * @throws IllegalArgumentException if {@code point} is blank
		 * @throws IOException              if the record cannot be read or written
		 */
		boolean wasFull(String point) throws IOException;

		/**
		 * Reserves the session of a request, as {@link SelectionSessions#reserve(SessionRequest)} does, if the series
		 * holds that session or is not full.
		 *
		 * @param request the session's request
		 * @return the session, or empty if the series is full and does not hold it
		 * @throws NullPointerException if {@code request} is null
		 * @throws IOException          if the request cannot be placed or the record cannot be read
		 */
		Optional<Reserved> reserve(SessionRequest request) throws IOException;
	}

	/**
	 * Runs one session.
	 *
	 * @param request the session's request
	 * @return the session's result
	 * @throws NullPointerException if {@code request} is null
	 * @throws IOException          if the session cannot run
	 * @throws InterruptedException if the operation is interrupted
	 */
	SessionResult run(SessionRequest request) throws IOException, InterruptedException;

	/**
	 * Decides the place of a session among the sessions of the same request without running it, so that the caller can
	 * reserve several sessions in the order that it wants and then run them side by side. The default places no session
	 * and runs the request when {@link Reserved#run()} is called.
	 *
	 * @param request the session's request
	 * @return the session, which {@link Reserved#run()} runs
	 * @throws NullPointerException if {@code request} is null
	 * @throws IOException          if the request cannot be placed
	 */
	default Reserved reserve(SessionRequest request) throws IOException
	{
		requireThat(request, "request").isNotNull();
		return () -> run(request);
	}

	/**
	 * Returns a series of sessions. The default records no session, so the series that it returns counts the sessions
	 * that are reserved through it alone.
	 *
	 * @param name    names the series among the series of these sessions
	 * @param maximum the most sessions that the series runs
	 * @return the series
	 * @throws NullPointerException     if {@code name} is null
	 * @throws IllegalArgumentException if {@code name} is blank or {@code maximum} is negative
	 */
	default Series series(String name, int maximum)
	{
		requireThat(name, "name").isNotBlank();
		requireThat(maximum, "maximum").isNotNegative();
		SelectionSessions sessions = this;
		return new Series()
		{
			private int held;

			@Override
			public boolean wasFull(String point)
			{
				requireThat(point, "point").isNotBlank();
				return held >= maximum;
			}

			@Override
			public Optional<Reserved> reserve(SessionRequest request) throws IOException
			{
				requireThat(request, "request").isNotNull();
				if (held >= maximum)
					return Optional.empty();
				Reserved reserved = sessions.reserve(request);
				++held;
				return Optional.of(reserved);
			}
		};
	}
}
