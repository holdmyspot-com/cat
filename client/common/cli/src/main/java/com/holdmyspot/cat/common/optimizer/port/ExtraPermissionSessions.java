package com.holdmyspot.cat.common.optimizer.port;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A {@link SessionPort} that applies a campaign's extra permissions and configured optimizer support profiles. A
 * trial or evaluator uses the profile in its request. Other operations delegate to the wrapped port.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the wrapped port is.
 */
public final class ExtraPermissionSessions implements SessionPort
{
	private final SessionPort delegate;
	private final ExtraPermissions extraPermissions;
	private final Map<SessionRole, TrialProfile> supportProfiles;

	/**
	 * Creates a port.
	 *
	 * @param delegate the port that starts the sessions
	 * @param extraPermissions the writes and hosts that every session needs beyond its own
	 * @throws NullPointerException if any argument is null
	 */
	public ExtraPermissionSessions(SessionPort delegate, ExtraPermissions extraPermissions)
	{
		this(delegate, extraPermissions, Map.of());
	}

	/**
	 * Creates a port that selects a profile for each configured support role.
	 *
	 * @param delegate the port that starts sessions
	 * @param extraPermissions the additional writes and hosts available to each session
	 * @param supportProfiles the profiles selected for support roles
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if a supplied profile is incomplete or is for a trial or evaluator
	 */
	public ExtraPermissionSessions(SessionPort delegate, ExtraPermissions extraPermissions,
		Map<SessionRole, TrialProfile> supportProfiles)
	{
		requireThat(delegate, "delegate").isNotNull();
		requireThat(extraPermissions, "extraPermissions").isNotNull();
		requireThat(supportProfiles, "supportProfiles").isNotNull();
		for (Map.Entry<SessionRole, TrialProfile> entry : supportProfiles.entrySet())
		{
			requireThat(entry.getKey(), "supportRole").isNotEqualTo(SessionRole.TRIAL).isNotEqualTo(SessionRole.EVALUATOR);
			requireThat(entry.getValue().isComplete(), "profile.isComplete()").isTrue();
		}
		this.delegate = delegate;
		this.extraPermissions = extraPermissions;
		this.supportProfiles = Map.copyOf(supportProfiles);
	}

	@Override
	public SessionHandle start(SessionRequest request) throws IOException
	{
		return delegate.start(configured(request));
	}

	@Override
	public TrialProfile effectiveProfile(SessionRequest request)
	{
		requireThat(request, "request").isNotNull();
		return supportProfiles.getOrDefault(request.role(), request.profile());
	}

	@Override
	public boolean recoversTrials()
	{
		return delegate.recoversTrials();
	}

	@Override
	public SessionHandle startTrial(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
		throws IOException
	{
		return delegate.startTrial(request.withExtraPermissions(extraPermissions), requestId, claim);
	}

	@Override
	public SessionHandle startContractAuthor(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
		throws IOException
	{
		return delegate.startContractAuthor(configured(request), requestId, claim);
	}

	/**
	 * Applies the campaign's settings to a new session request.
	 *
	 * @param request the original request
	 * @return the request with its selected profile and extra permissions
	 */
	private SessionRequest configured(SessionRequest request)
	{
		return request.withProfile(effectiveProfile(request)).withExtraPermissions(extraPermissions);
	}

	@Override
	public SessionResult.Completed recoverContractAuthor(SessionRequest request, RetainedTrialClaim predecessor,
		RetainedTrialClaim successor) throws IOException
	{
		return delegate.recoverContractAuthor(request, predecessor, successor);
	}

	@Override
	public boolean recoversContractAuthor()
	{
		return delegate.recoversContractAuthor();
	}

	@Override
	public RetainedTrialResponse retainedTrial(RetainedTrialRequest request) throws IOException
	{
		return delegate.retainedTrial(request);
	}

	@Override
	public Optional<Instant> sharedHoldUntil(Instant now) throws IOException
	{
		return delegate.sharedHoldUntil(now);
	}

	@Override
	public int sessionEnvironmentVersion()
	{
		return delegate.sessionEnvironmentVersion();
	}

	@Override
	public String sessionEnvironmentRelease()
	{
		return delegate.sessionEnvironmentRelease();
	}

	@Override
	public int evaluatorVersion()
	{
		return delegate.evaluatorVersion();
	}

	@Override
	public SessionEvidence readEvidence(Path transcript) throws IOException
	{
		return delegate.readEvidence(transcript);
	}

	@Override
	public boolean reportsExitStatus()
	{
		return delegate.reportsExitStatus();
	}

	@Override
	public Optional<AuthenticationEvidence> authentication() throws IOException
	{
		return delegate.authentication();
	}

	@Override
	public List<String> unapprovedHooks(Path plugin) throws IOException
	{
		return delegate.unapprovedHooks(plugin);
	}

	@Override
	public Optional<String> findHeldOutExposure(Path project) throws IOException
	{
		return delegate.findHeldOutExposure(project);
	}

	@Override
	public List<Path> deniedReads(Part part) throws IOException
	{
		return delegate.deniedReads(part);
	}

	@Override
	public LoadedSources loadedSources(Path project, List<PluginBase> plugins) throws IOException
	{
		return delegate.loadedSources(project, plugins);
	}

	@Override
	public List<HookRegistration> hookRegistrations(Path project, List<PluginBase> plugins) throws IOException
	{
		return delegate.hookRegistrations(project, plugins);
	}

	@Override
	public List<HookInvocation> earlyHooks(Path project, List<PluginBase> plugins, Optional<Path> home, String prompt)
		throws IOException
	{
		return delegate.earlyHooks(project, plugins, home, prompt);
	}

	@Override
	public List<Path> installedPlugins(String name) throws IOException
	{
		return delegate.installedPlugins(name);
	}

	@Override
	public List<String> installedPluginNames() throws IOException
	{
		return delegate.installedPluginNames();
	}

	@Override
	public List<Path> resultsFolders()
	{
		return delegate.resultsFolders();
	}

	@Override
	public Path heldOutResultsFolder()
	{
		return delegate.heldOutResultsFolder();
	}

	@Override
	public String toString()
	{
		return "ExtraPermissionSessions[" + delegate + "]";
	}
}
