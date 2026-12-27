package com.holdmyspot.cat.common.optimizer.cli;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.cli.PeerTrialProtocol.Launch;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TurnObserver;
import com.holdmyspot.cat.common.runner.RetainedTrialUnresumableException;
import com.holdmyspot.cat.common.secrets.HarnessTrialAccess;
import com.holdmyspot.cat.common.secrets.HarnessTrialSecrets;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Runs one tracked trial from the installed harness's own adapter.
 */
public final class HarnessTrial
{
	static
	{
		HarnessTrialSecrets.setHarnessTrialAccess(new HarnessTrialAccess()
		{
			@Override
			public ObjectNode resultMessage(JsonMapper json, SessionHandle handle, SessionResult result)
			{
				return HarnessTrial.resultMessage(new PeerTrialProtocol(json), handle, result);
			}

			@Override
			public int run(AbstractOptimizerCommandScope scope, InputStream input, OutputStream output)
			{
				return HarnessTrial.run(scope, _ ->
				{
					throw new UnsupportedOperationException("This access starts no trial session");
				}, input, output);
			}

			@Override
			public SessionRequest startedRequest(JsonMapper json, JsonNode start) throws IOException
			{
				return new PeerTrialProtocol(json).start(start).request();
			}
		});
	}

	static final String COMMAND = "harness-trial";

	/**
	 * Serves the owner's trial through stdin and stdout, with all platform behavior in the installed harness.
	 *
	 * @param scope         the installed harness's scope
	 * @param trialSessions creates the installed harness's trial adapter for the owner's launch
	 * @param input         the owner control pipe
	 * @param output        the peer event pipe
	 * @return 0 if the exchange delivered its typed result, or 1 if the result pipe failed
	 */
	static int run(AbstractOptimizerCommandScope scope, Function<Launch, SessionPort> trialSessions, InputStream input,
		OutputStream output)
	{
		PeerTrialProtocol protocol = new PeerTrialProtocol(scope.json());
		BufferedReader fromOwner = new BufferedReader(new InputStreamReader(input, UTF_8));
		Writer toOwner = new OutputStreamWriter(output, UTF_8);
		try
		{
			JsonNode first = protocol.receive(fromOwner);
			if (first == null)
				throw new IOException("The owner sent no trial");
			// Read first, so that the owner has delivered its record and receives the reason of a refusal
			scope.validatePrograms();
			Launch launch = protocol.start(first);
			if (launch.harness() != scope.harness())
				throw new IOException("The trial targeted another harness");
			SessionPort sessions = trialSessions.apply(launch);
			serve(new Trial(scope, sessions, protocol, fromOwner, toOwner), launch);
			return 0;
		}
		catch (RetainedTrialUnresumableException e)
		{
			return failure(protocol, toOwner, e.getMessage(), true);
		}
		catch (IOException | RuntimeException e)
		{
			return failure(protocol, toOwner, e.getMessage(), false);
		}
	}

	/**
	 * Reports a trial or control failure distinctly from a guarded continuation that cannot resume.
	 *
	 * @param protocol    the trial protocol
	 * @param output      the owner event pipe
	 * @param reason      describes the failure, or null when no explanation is available
	 * @param unresumable whether the broker rejected a retained continuation
	 * @return 0 if the owner received a failure record, or 1 if the pipe failed
	 */
	private static int failure(PeerTrialProtocol protocol, Writer output, String reason, boolean unresumable)
	{
		if (reason == null || reason.isBlank())
			reason = "The harness trial failed";
		try
		{
			protocol.send(output, protocol.record("failure").put("unresumable", unresumable).put("reason", reason));
			return 0;
		}
		catch (IOException _)
		{
			return 1;
		}
	}

	/**
	 * Starts and awaits the peer trial while a separate reader accepts owner decisions and interrupts.
	 *
	 * @param trial  holds the exchange and observer
	 * @param launch the original assignment and optional continuation
	 * @throws IOException if the peer or the exchange fails
	 */
	private static void serve(Trial trial, Launch launch) throws IOException
	{
		SessionRequest request = launch.request();
		if (launch.progress() != null)
		{
			trial.progress = launch.progress();
			request = request.withTurnObserver(trial);
		}
		SessionHandle handle = trial.sessions.startTrial(request, launch.requestId(), Optional.ofNullable(launch.claim()));
		Thread control = Thread.ofVirtual().name("harness-trial-owner").start(() -> trial.readControl(handle));
		try
		{
			SessionResult result = handle.completion().toCompletableFuture().get();
			IOException problem = trial.controlFailure.get();
			if (problem != null)
				throw problem;
			if (result instanceof SessionResult.Completed completed)
				trial.retain(completed);
			trial.protocol.send(trial.output, resultMessage(trial.protocol, handle, result));
		}
		catch (ExecutionException e)
		{
			if (e.getCause() instanceof IOException problem)
				throw problem;
			throw new IOException("The harness could not complete the trial", e.getCause());
		}
		catch (InterruptedException e)
		{
			handle.interrupt();
			Thread.currentThread().interrupt();
			throw new IOException("Interrupted while awaiting the harness trial", e);
		}
		finally
		{
			control.interrupt();
		}
	}

	/**
	 * Builds the record that delivers a finished trial to the owner.
	 *
	 * @param protocol the trial protocol
	 * @param handle   the finished trial
	 * @param result   how the trial ended
	 * @return the record, which has no {@code all_agents_tool_calls} field if the trial cannot tell the number
	 */
	private static ObjectNode resultMessage(PeerTrialProtocol protocol, SessionHandle handle, SessionResult result)
	{
		ObjectNode message = protocol.record("result");
		message.set("session", protocol.result(result));
		handle.toolCallCount().ifPresent(count -> message.put("all_agents_tool_calls", count));
		return message;
	}

	/**
	 * Keeps the turn gate in the harness while the owner records the decisions.
	 */
	private static final class Trial implements TurnObserver
	{
		private final AbstractOptimizerCommandScope scope;
		private final SessionPort sessions;
		private final PeerTrialProtocol protocol;
		private final BufferedReader input;
		private final Writer output;
		private final AtomicReference<PendingTurn> pending = new AtomicReference<>();
		private final AtomicReference<IOException> controlFailure = new AtomicReference<>();
		private TurnObserver.Progress progress;

		/**
		 * Creates a trial exchange.
		 *
		 * @param scope    the installed harness's scope
		 * @param sessions the installed harness's adapter
		 * @param protocol the trial protocol
		 * @param input    the owner records
		 * @param output   the harness records
		 */
		private Trial(AbstractOptimizerCommandScope scope, SessionPort sessions, PeerTrialProtocol protocol,
			BufferedReader input, Writer output)
		{
			this.scope = scope;
			this.sessions = sessions;
			this.protocol = protocol;
			this.input = input;
			this.output = output;
		}

		@Override
		public boolean endAfter(int turn, SessionResult.Completed result) throws IOException
		{
			retain(result);
			PendingTurn decision = new PendingTurn(turn, new CompletableFuture<>());
			pending.set(decision);
			try
			{
				IOException problem = controlFailure.get();
				if (problem != null)
					throw problem;
				ObjectNode message = protocol.record("turn").put("turn", turn);
				message.set("session", protocol.result(result));
				protocol.send(output, message);
				progress = decision.completion().get();
				return progress.endedEarly();
			}
			catch (ExecutionException e)
			{
				throw new IOException("The owner did not decide the harness turn", e.getCause());
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
				throw new IOException("Interrupted while awaiting the owner's turn decision", e);
			}
			finally
			{
				pending.set(null);
			}
		}

		@Override
		public TurnObserver.Progress progress()
		{
			return progress;
		}

		@Override
		public Map<String, Integer> settledAssertions()
		{
			return progress.settledAssertions();
		}

		/**
		 * Retains evidence through the latest turn before publishing its result to the owner.
		 *
		 * @param result the evidence paths
		 * @throws IOException if the native activity cannot be parsed or saved
		 */
		private void retain(SessionResult.Completed result) throws IOException
		{
			PeerTrialEvidence.write(scope.json(), scope.fileReplacer(), result.transcript(),
				sessions.readEvidence(result.transcript()));
		}

		/**
		 * Accepts only turn decisions and interruption requests until the owner closes its pipe.
		 *
		 * @param handle the running harness trial
		 */
		private void readControl(SessionHandle handle)
		{
			try
			{
				for (JsonNode message = protocol.receive(input); message != null; message = protocol.receive(input))
				{
					switch (PeerTrialProtocol.type(message))
					{
						case "decision" -> decide(message);
						case "interrupt" -> handle.interrupt();
						default -> throw new IOException("Unknown owner trial control record");
					}
				}
				throw new IOException("The owner disconnected from the harness trial");
			}
			catch (IOException | RuntimeException e)
			{
				IOException problem = new IOException("The owner stopped sending trial control records", e);
				controlFailure.set(problem);
				PendingTurn decision = pending.get();
				if (decision != null)
					decision.completion().completeExceptionally(problem);
				try
				{
					handle.interrupt();
				}
				catch (IOException failure)
				{
					problem.addSuppressed(failure);
				}
			}
		}

		/**
		 * Delivers the owner's decision only to the current turn.
		 *
		 * @param message the decision record
		 * @throws IOException if it does not name the turn awaiting a decision
		 */
		private void decide(JsonNode message) throws IOException
		{
			PendingTurn decision = pending.get();
			TurnObserver.Progress answer = protocol.progress(message.path("progress"));
			if (decision == null || answer.completedTurn() != decision.turn() ||
				!decision.completion().complete(answer))
			{
				throw new IOException("The owner answered an unexpected harness trial turn");
			}
		}
	}

	/**
	 * One completed turn waiting for the owner to persist and return its decision.
	 *
	 * @param turn       the completed turn
	 * @param completion the owner's decision
	 */
	private record PendingTurn(int turn, CompletableFuture<TurnObserver.Progress> completion)
	{
	}

	/**
	 * Prevents construction.
	 */
	private HarnessTrial()
	{
	}
}
