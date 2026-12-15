package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Asks the problem type cases of one tier in fresh sessions, at most a limit of them at once, and records each answer
 * of a completed session in a journal.
 * <p>
 * Only the sessions run on other threads. The caller's thread reads each completed session's answer with the probe and
 * writes it to the journal, so a probe, which need not be thread-safe, is never called from two threads. When a
 * session fails, throws or does not complete, no session that has not started starts, the sessions that are running
 * finish and are recorded, and the failure of the first case in the order of the cases is thrown.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the sessions and the journal are.
 */
final class TierAsker
{
	private final TierSessions sessions;
	private final TierJournal journal;
	private final int limit;

	/**
	 * Creates an asker.
	 *
	 * @param sessions runs the sessions
	 * @param journal  remembers the answers of the sessions that completed
	 * @param limit    the most sessions that run at once
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code limit} is not positive
	 */
	TierAsker(TierSessions sessions, TierJournal journal, int limit)
	{
		requireThat(sessions, "sessions").isNotNull();
		requireThat(journal, "journal").isNotNull();
		requireThat(limit, "limit").isPositive();
		this.sessions = sessions;
		this.journal = journal;
		this.limit = limit;
	}

	/**
	 * Asks the cases that the journal had no answer for.
	 *
	 * @param problemType the problem type
	 * @param tier        the tier whose agent answers
	 * @param agent       the agent that the sessions run under
	 * @param probe       reads the answer of a completed session
	 * @param pending     the cases to ask
	 * @param answers     receives the answer of each case at the case's index
	 * @param observed    receives the model and effort that the harness reported for each case's session at the case's
	 *                    index, which stays null for a session whose events named neither
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a session fails or does not complete, or the journal fails
	 * @throws InterruptedException if the thread is interrupted, in which case the running sessions are interrupted
	 */
	void ask(TierProblemType problemType, AgentTier tier, String agent, ProblemTypeProbe probe, List<Ask> pending,
		String[] answers, Observed[] observed) throws IOException, InterruptedException
	{
		requireThat(problemType, "problemType").isNotNull();
		requireThat(tier, "tier").isNotNull();
		requireThat(agent, "agent").isNotNull();
		requireThat(probe, "probe").isNotNull();
		requireThat(pending, "pending").isNotNull();
		requireThat(answers, "answers").isNotNull();
		requireThat(observed, "observed").isNotNull();
		if (pending.isEmpty())
			return;
		Reader reader = new Reader(problemType, tier, probe, answers, observed);
		if (limit == 1 || pending.size() == 1)
		{
			for (Ask ask : pending)
				reader.read(ask, sessions.run(ask.request(), problemType.role(), agent));
			return;
		}
		AtomicBoolean stopped = new AtomicBoolean();
		try (ExecutorService executor = Executors.newFixedThreadPool(Math.min(limit, pending.size()),
			Thread.ofVirtual().factory()))
		{
			try
			{
				CompletionService<Asked> done = new ExecutorCompletionService<>(executor);
				for (Ask ask : pending)
					done.submit(() -> run(ask, problemType, agent, stopped));
				Failure first = null;
				for (Ask ignored : pending)
				{
					Asked asked = take(done);
					Exception failure = asked.failure();
					if (failure == null && asked.result() != null)
					{
						try
						{
							reader.read(asked.ask(), asked.result());
						}
						catch (IOException e)
						{
							failure = e;
						}
					}
					if (failure != null)
					{
						stopped.set(true);
						if (first == null || asked.ask().index() < first.index())
							first = new Failure(asked.ask().index(), failure);
					}
				}
				if (first != null)
					first.rethrow();
			}
			catch (InterruptedException e)
			{
				executor.shutdownNow();
				throw e;
			}
		}
	}

	/**
	 * Runs the session of one case unless the asker has stopped.
	 *
	 * @param ask         the case to ask
	 * @param problemType the problem type
	 * @param agent       the agent that the session runs under
	 * @param stopped     set when a session has failed, so that the sessions that have not started do not start
	 * @return the session's result or failure, or neither if the session did not start
	 */
	private Asked run(Ask ask, TierProblemType problemType, String agent, AtomicBoolean stopped)
	{
		if (stopped.get())
			return new Asked(ask, null, null);
		try
		{
			SessionResult result = sessions.run(ask.request(), problemType.role(), agent);
			if (!(result instanceof SessionResult.Completed))
				stopped.set(true);
			return new Asked(ask, result, null);
		}
		catch (IOException | InterruptedException | RuntimeException e)
		{
			stopped.set(true);
			return new Asked(ask, null, e);
		}
	}

	/**
	 * Waits for the next session to end.
	 *
	 * @param done the sessions' completion service
	 * @return the session that ended
	 * @throws InterruptedException if the thread is interrupted
	 */
	private static Asked take(CompletionService<Asked> done) throws InterruptedException
	{
		try
		{
			return done.take().get();
		}
		catch (ExecutionException e)
		{
			// The tasks catch everything except an Error
			if (e.getCause() instanceof Error error)
				throw error;
			throw new IllegalStateException(e);
		}
	}

	/**
	 * One case to ask.
	 *
	 * @param index           the case's position in the problem type's cases
	 * @param key             the journal key of the answer
	 * @param problemTypeCase the case
	 * @param request         the request of the session that asks the case
	 */
	record Ask(int index, String key, ProblemTypeCase problemTypeCase, SessionRequest request)
	{
	}

	/**
	 * What a session of a case ended with.
	 *
	 * @param ask     the case
	 * @param result  the session's result, or {@code null} if it did not start or threw
	 * @param failure what the session threw, or {@code null}
	 */
	private record Asked(Ask ask, SessionResult result, Exception failure)
	{
	}

	/**
	 * The failure of the first case in the order of the cases.
	 *
	 * @param index   the case's position
	 * @param failure the failure
	 */
	private record Failure(int index, Exception failure)
	{
		/**
		 * Throws the failure.
		 *
		 * @throws IOException          if the failure is one
		 * @throws InterruptedException if the failure is one
		 */
		void rethrow() throws IOException, InterruptedException
		{
			switch (failure)
			{
				case IOException e -> throw e;
				case InterruptedException e -> throw e;
				case RuntimeException e -> throw e;
				default -> throw new IllegalStateException(failure);
			}
		}
	}

	/**
	 * The model and the effort that the harness reported for a session.
	 *
	 * @param model  the model, or {@code null} if the harness's events named none
	 * @param effort the effort, or {@code null} if the harness's events named none
	 */
	record Observed(String model, String effort)
	{
	}

	/**
	 * Reads the answers of completed sessions and records them.
	 */
	private final class Reader
	{
		private final TierProblemType problemType;
		private final AgentTier tier;
		private final ProblemTypeProbe probe;
		private final String[] answers;
		private final Observed[] observed;

		/**
		 * Creates a reader.
		 *
		 * @param problemType the problem type
		 * @param tier        the tier
		 * @param probe       reads an answer
		 * @param answers     receives the answers
		 * @param observed    receives the model and effort that the sessions ran on
		 */
		private Reader(TierProblemType problemType, AgentTier tier, ProblemTypeProbe probe, String[] answers,
			Observed[] observed)
		{
			this.problemType = problemType;
			this.tier = tier;
			this.probe = probe;
			this.answers = answers;
			this.observed = observed;
		}

		/**
		 * Reads the answer of a session and records it.
		 *
		 * @param ask    the case that the session asked
		 * @param result the session's result
		 * @throws IOException if the session did not complete or the journal cannot be written
		 */
		private void read(Ask ask, SessionResult result) throws IOException
		{
			SessionResult.Completed completed = switch (result)
			{
				case SessionResult.Completed value -> value;
				case SessionResult other -> throw new IOException("The session that asked the " + problemType.label() +
					" problem type case '" + ask.problemTypeCase().id() + "' of the " + tier.suffix() +
					" tier did not complete: " + other);
			};
			String answer = probe.answer(completed);
			// The observation goes first: a journal that holds an answer without it would give the rerun no model
			if (completed.model() != null)
				journal.recordAnswer(TierMeasurement.observedModelKey(ask.key()), completed.model());
			if (completed.reasoning() != null)
				journal.recordAnswer(TierMeasurement.observedEffortKey(ask.key()), completed.reasoning());
			journal.recordAnswer(ask.key(), answer);
			answers[ask.index()] = answer;
			observed[ask.index()] = new Observed(completed.model(), completed.reasoning());
		}
	}
}
