package com.holdmyspot.cat.common.optimizer.port;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A {@link SessionPort} that applies a campaign's extra permissions and starts each optimizer role under the model and
 * effort that its role agent names. A trial or evaluator uses the profile in its request. Other operations delegate to
 * the wrapped port.
 * <p>
 * The port resolves a role's agent each time that it starts a session of the role, so a change to the agent's
 * definition applies to the next session. A role that has tiers runs under the agent of the tier that the role tiers
 * give it at that moment.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the wrapped port and the role agents are.
 */
public final class ExtraPermissionSessions implements SessionPort
{
	private final SessionPort delegate;
	private final ExtraPermissions extraPermissions;
	private final RoleAgents roleAgents;
	private final RoleTiers roleTiers;

	/**
	 * Creates a port whose roles that have tiers run at their default tier.
	 *
	 * @param delegate the port that starts sessions
	 * @param extraPermissions the additional writes and hosts available to each session
	 * @param roleAgents resolves the agent of each optimizer role
	 * @throws NullPointerException if any argument is null
	 */
	public ExtraPermissionSessions(SessionPort delegate, ExtraPermissions extraPermissions, RoleAgents roleAgents)
	{
		this(delegate, extraPermissions, roleAgents, RoleTiers.DEFAULT);
	}

	/**
	 * Creates a port.
	 *
	 * @param delegate the port that starts sessions
	 * @param extraPermissions the additional writes and hosts available to each session
	 * @param roleAgents resolves the agent of each optimizer role
	 * @param roleTiers chooses the tier that each role with tiers runs at
	 * @throws NullPointerException if any argument is null
	 */
	public ExtraPermissionSessions(SessionPort delegate, ExtraPermissions extraPermissions, RoleAgents roleAgents,
		RoleTiers roleTiers)
	{
		requireThat(delegate, "delegate").isNotNull();
		requireThat(extraPermissions, "extraPermissions").isNotNull();
		requireThat(roleAgents, "roleAgents").isNotNull();
		requireThat(roleTiers, "roleTiers").isNotNull();
		this.delegate = delegate;
		this.extraPermissions = extraPermissions;
		this.roleAgents = roleAgents;
		this.roleTiers = roleTiers;
	}

	@Override
	public SessionHandle start(SessionRequest request) throws IOException
	{
		return delegate.start(configured(request));
	}

	/**
	 * Returns the role agent that a session of a request runs under. The prompt approach ranker and the prompt author run
	 * under their own agents, the evaluator refusal analyst under its own agent, the trial failure classifier under the
	 * agent of the tier that the role tiers choose, and every job of the contract author (writing the contract, writing
	 * evaluator trials, rewriting an assertion, writing altered texts and repairing an assertion) under the contract
	 * author's agent.
	 *
	 * @param request what the session needs
	 * @return the agent's name with the model and effort that its definition names now, or empty if the request's role
	 *   is a trial or an evaluator
	 * @throws NullPointerException if {@code request} is null
	 * @throws IOException if the agent cannot be resolved
	 */
	@Override
	public Optional<RoleAgentResolution> roleAgent(SessionRequest request) throws IOException
	{
		requireThat(request, "request").isNotNull();
		Optional<RoleAgent> role = switch (request.role())
		{
			case TRIAL, EVALUATOR -> Optional.empty();
			case EVALUATOR_REFUSAL_ANALYST -> Optional.of(RoleAgent.EVALUATOR_REFUSAL_ANALYST);
			case TRIAL_FAILURE_CLASSIFIER -> Optional.of(RoleAgent.TRIAL_FAILURE_CLASSIFIER);
			case PROMPT_APPROACH_RANKER -> Optional.of(RoleAgent.PROMPT_APPROACH_RANKER);
			case PROMPT_AUTHOR -> Optional.of(RoleAgent.PROMPT_AUTHOR);
			case CONTRACT_AUTHOR, EVALUATOR_TRIALS_AUTHOR, ASSERTION_REWRITER, ALTERED_TEXT_AUTHOR ->
				Optional.of(RoleAgent.CONTRACT_AUTHOR);
		};
		if (role.isEmpty())
			return Optional.empty();
		if (role.get().defaultTier().isPresent())
			return Optional.of(roleAgents.resolve(role.get(), roleTiers.tier(role.get())));
		return Optional.of(roleAgents.resolve(role.get()));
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
	 * @throws IOException if the role's agent cannot be resolved
	 */
	private SessionRequest configured(SessionRequest request) throws IOException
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
	public StoryExpansion expandStories(List<IdentifiedStory> stories) throws IOException
	{
		return delegate.expandStories(stories);
	}

	@Override
	public String storyForm()
	{
		return delegate.storyForm();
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
	public List<Path> unloadedSettingsFiles()
	{
		return delegate.unloadedSettingsFiles();
	}

	@Override
	public List<String> unloadedSettings(Path project) throws IOException
	{
		return delegate.unloadedSettings(project);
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
