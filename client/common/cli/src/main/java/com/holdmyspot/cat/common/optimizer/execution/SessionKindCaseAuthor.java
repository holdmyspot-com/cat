package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.KindCase;
import com.holdmyspot.cat.common.optimizer.contract.KindCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierKind;
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Writes kind cases with sessions of the contract author. Each job is one fresh session that runs under the contract
 * author's agent, and a response that the protocol refuses fails the job.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the sessions are.
 */
public final class SessionKindCaseAuthor implements KindCaseAuthor
{
	private final KindCasesProtocol protocol;
	private final TierSessions sessions;
	private final RoleAgents agents;
	private final Path work;

	/**
	 * Creates an author.
	 *
	 * @param protocol the protocol
	 * @param sessions runs the sessions
	 * @param agents   resolves the contract author's agent
	 * @param work     the directory that holds the directory of each session, which is created if it is missing
	 * @throws NullPointerException if any argument is null
	 */
	public SessionKindCaseAuthor(KindCasesProtocol protocol, TierSessions sessions, RoleAgents agents, Path work)
	{
		requireThat(protocol, "protocol").isNotNull();
		requireThat(sessions, "sessions").isNotNull();
		requireThat(agents, "agents").isNotNull();
		requireThat(work, "work").isNotNull();
		this.protocol = protocol;
		this.sessions = sessions;
		this.agents = agents;
		this.work = work;
	}

	@Override
	public KindCases write(TierKind kind) throws IOException, InterruptedException
	{
		requireThat(kind, "kind").isNotNull();
		RoleAgentResolution author = agents.resolve(RoleAgent.CONTRACT_AUTHOR);
		SessionRequest request = protocol.writeRequest(directory(), author.profile(), kind);
		return protocol.readCases(completed(request, author, "write the kind cases of " + kind.label()), kind);
	}

	@Override
	public List<KindCase> replace(TierKind kind, List<KindCase> voided) throws IOException, InterruptedException
	{
		requireThat(kind, "kind").isNotNull();
		requireThat(voided, "voided").isNotEmpty();
		RoleAgentResolution author = agents.resolve(RoleAgent.CONTRACT_AUTHOR);
		SessionRequest request = protocol.replaceRequest(directory(), author.profile(), kind, voided);
		return protocol.readReplacements(completed(request, author, "replace the void kind cases of " + kind.label()),
			kind, voided);
	}

	/**
	 * Creates the empty directory that a session works in.
	 *
	 * @return the directory
	 * @throws IOException if the directory cannot be created
	 */
	private Path directory() throws IOException
	{
		Files.createDirectories(work);
		return Files.createTempDirectory(work, "kind-cases-");
	}

	/**
	 * Runs a session and requires it to complete.
	 *
	 * @param request the request
	 * @param author  the contract author agent that the session runs under
	 * @param job     what the session does, for the message of a failure
	 * @return the completed session
	 * @throws IOException          if the session does not complete
	 * @throws InterruptedException if the thread is interrupted
	 */
	private SessionResult.Completed completed(SessionRequest request, RoleAgentResolution author, String job)
		throws IOException, InterruptedException
	{
		return switch (sessions.run(request, RoleAgent.CONTRACT_AUTHOR, author.agent()))
		{
			case SessionResult.Completed completed -> completed;
			case SessionResult other -> throw new IOException("The contract author session that was to " + job +
				" did not complete: " + other);
		};
	}
}
