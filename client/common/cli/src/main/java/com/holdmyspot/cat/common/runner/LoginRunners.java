package com.holdmyspot.cat.common.runner;

import com.holdmyspot.cat.common.runner.launcher.ChildBound;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import com.holdmyspot.cat.common.runner.login.CodexLoginService;
import com.holdmyspot.cat.common.runner.login.LoginFolderRefusal;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.that;

/**
 * Selects the runners of the launches that a request server starts, and gives each the variables through which it
 * reaches the server's login service, which this object starts and closes. A launch under a policy that lets the
 * session's commands change the folder that holds the service's folder, and every launch of a server that has no
 * service, gets the reason instead of the service's socket and key, so that its runner refuses only a session that
 * needs the service. A server that has a service also gives each runner the service's folder, which the runner denies
 * the session's commands.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class LoginRunners implements Closeable
{
	private final RequestServer.Session session;
	private final ChildBound bound;
	private final RequestServer.Host host;
	/**
	 * The server's login service, or null if the server has none.
	 */
	private final CodexLoginService service;
	/**
	 * Why the server has no login service, or null if it has one.
	 */
	private final String refusal;

	/**
	 * Creates the selector of a server's runners.
	 *
	 * @param session the session that runs the server
	 * @param bound   bounds each requested session by the session's policy
	 * @param host    what the plugin gives the server
	 * @param service the server's login service, or null if the server has none
	 * @param refusal why the server has no login service, or null if it has one
	 */
	private LoginRunners(RequestServer.Session session, ChildBound bound, RequestServer.Host host,
		CodexLoginService service, String refusal)
	{
		this.session = session;
		this.bound = bound;
		this.host = host;
		this.service = service;
		this.refusal = refusal;
	}

	/**
	 * Starts the server's login service, preferring the configuration folder of the session's harness for the folder of
	 * its socket. The server has no service if the session's commands may change every folder that could hold it.
	 *
	 * @param session the session that runs the server
	 * @param bound   bounds each requested session by the session's policy
	 * @param host    what the plugin gives the server
	 * @return the runners of the server's launches, which close the service
	 * @throws IOException if the service cannot start for another reason
	 */
	static LoginRunners start(RequestServer.Session session, ChildBound bound, RequestServer.Host host)
		throws IOException
	{
		assert that(session, "session").isNotNull().elseThrow();
		assert that(bound, "bound").isNotNull().elseThrow();
		assert that(host, "host").isNotNull().elseThrow();
		try
		{
			return new LoginRunners(session, bound, host,
				host.logins().start(session.configurationDirectory(), topLevelPolicy(bound)), null);
		}
		catch (LoginFolderRefusal e)
		{
			return new LoginRunners(session, bound, host, null, e.getMessage());
		}
	}

	/**
	 * Closes the server's login service, if it has one.
	 *
	 * @throws IOException if the service cannot close
	 */
	@Override
	public void close() throws IOException
	{
		if (service != null)
			service.close();
	}

	/**
	 * Returns the selector of the runners of one launch, each given the login service's socket and key, or why it gets
	 * none, as the session's policy read now decides.
	 *
	 * @param probe the outcome of the sandbox probe of the command that asks for the launch, or null if it has none
	 * @return the selector
	 * @throws SessionRefusedException if the session's policy cannot be read safely
	 */
	RequestedRunner.Resolver forLaunch(CommandProbe probe) throws SessionRefusedException
	{
		return host.starter().apply(variables(probe));
	}

	/**
	 * Returns the reader of the policy of the session's main thread that the login service uses. The service checks
	 * where it puts its socket, and a keyring login, against that policy, which bounds every launch of the session,
	 * whichever thread or nested session asks for it.
	 *
	 * @param bound the bound of the session's launches
	 * @return the reader
	 */
	private static CodexLoginService.TopLevelPolicy topLevelPolicy(ChildBound bound)
	{
		return new CodexLoginService.TopLevelPolicy()
		{
			@Override
			public ParentPolicy read() throws IOException
			{
				return bound.parentPolicy(Optional.empty());
			}

			@Override
			public List<ParentPolicy> readings() throws IOException
			{
				return bound.readings(Optional.empty());
			}
		};
	}

	/**
	 * Returns the variables of one launch's runner that concern the login service.
	 *
	 * @param probe the outcome of the sandbox probe of the command that asks for the launch, or null if it has none
	 * @return the variables
	 * @throws SessionRefusedException if the session's policy cannot be read safely
	 */
	private Map<String, String> variables(CommandProbe probe) throws SessionRefusedException
	{
		if (service == null)
			return CodexLoginService.unavailableVariables(refusal);

		// A command of the main thread or of the asking thread could replace the socket, and the asking command's probe
		// can show a sandbox that the session's settings do not
		List<ParentPolicy> readings = new ArrayList<>(bound.readings(Optional.empty()));
		readings.addAll(bound.readings(session.askingThread(), Optional.ofNullable(probe)));
		return service.runnerVariables(readings);
	}
}
