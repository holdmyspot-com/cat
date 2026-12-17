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
}
