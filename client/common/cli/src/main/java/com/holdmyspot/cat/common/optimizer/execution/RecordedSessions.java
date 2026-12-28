package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.port.HookInvocation;
import com.holdmyspot.cat.common.optimizer.port.HookRegistration;
import com.holdmyspot.cat.common.optimizer.port.LoadedSources;
import com.holdmyspot.cat.common.optimizer.port.PluginBase;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.RetainedTrialClaim;
import com.holdmyspot.cat.common.runner.RetainedTrialRequest;
import com.holdmyspot.cat.common.runner.RetainedTrialResponse;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A {@link SessionPort} that writes a session usage record for each session that it starts, under a fixed stage and
 * harness, for the sessions that a command starts outside the driver, which records its own.
 * <p>
 * A session's record names the role of its request and, for a role that has an agent, the agent and the profile that
 * the agent resolves to. A caller that starts a session whose request does not tell what the session is, such as the
 * assertion linter, names the role and agent itself with {@link #start(SessionRequest, String, String)}.
 * <p>
 * A record that cannot be written stops the next session that the port starts. Other operations delegate to the wrapped
 * port.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the wrapped port is.
 */
public final class RecordedSessions implements SessionPort
{
	private final SessionPort delegate;
	private final SessionUsageRecorder recorder;
	private final Harness harness;
	private final OptimizationStage stage;
	private final String evaluatorAgent;

	/**
	 * Creates a port.
	 *
	 * @param delegate the port that starts the sessions
	 * @param recorder writes the records
	 * @param harness the harness that runs the sessions
	 * @param stage the stage that the sessions belong to
	 * @throws NullPointerException if any argument is null
	 */
	public RecordedSessions(SessionPort delegate, SessionUsageRecorder recorder, Harness harness,
		OptimizationStage stage)
	{
		this(delegate, recorder, harness, stage, null);
	}

	/**
	 * Creates a port.
	 *
	 * @param delegate the port that starts the sessions
	 * @param recorder writes the records
	 * @param harness the harness that runs the sessions
	 * @param stage the stage that the sessions belong to
	 * @param evaluatorAgent the agent that the record of an evaluator session names when the caller names none, or
	 *   {@code null} for none
	 * @throws NullPointerException if any argument other than {@code evaluatorAgent} is null
	 */
	private RecordedSessions(SessionPort delegate, SessionUsageRecorder recorder, Harness harness,
		OptimizationStage stage, String evaluatorAgent)
	{
		requireThat(delegate, "delegate").isNotNull();
		requireThat(recorder, "recorder").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(stage, "stage").isNotNull();
		this.delegate = delegate;
		this.recorder = recorder;
		this.harness = harness;
		this.stage = stage;
		this.evaluatorAgent = evaluatorAgent;
	}

	/**
	 * Returns a port that names an agent in the record of each evaluator session whose caller names none, with the same
	 * recorder and stage. The evaluator of a contract runs under its harness's xhigh-tier agent without the contract
	 * storing the agent's name.
	 *
	 * @param agent the agent
	 * @return the port
	 * @throws NullPointerException if {@code agent} is null
	 * @throws IllegalArgumentException if {@code agent} is blank
	 */
	public RecordedSessions withEvaluatorAgent(String agent)
	{
		requireThat(agent, "agent").isNotBlank();
		return new RecordedSessions(delegate, recorder, harness, stage, agent);
	}

	/**
	 * Returns a port that records the sessions that it starts under another stage, with the same recorder.
	 *
	 * @param other the stage
	 * @return the port
	 * @throws NullPointerException if {@code other} is null
	 */
	public RecordedSessions withStage(OptimizationStage other)
	{
		return new RecordedSessions(delegate, recorder, harness, other, evaluatorAgent);
	}

	@Override
	public SessionHandle start(SessionRequest request) throws IOException
	{
		recorder.check();
		return record(delegate.start(request), request, null, null);
	}

	@Override
	public SessionHandle startEvaluator(SessionRequest request, String agent) throws IOException
	{
		requireThat(request, "request").isNotNull();
		recorder.check();
		String recorded = agent;
		if (recorded == null)
			recorded = evaluatorAgent;
		return record(delegate.start(request), request, request.role().label(), recorded);
	}

	/**
	 * Starts a session and records it under a role and agent that the caller names.
	 *
	 * @param request what the session needs
	 * @param role the role that the record names
	 * @param agent the agent that the record names, or {@code null} if no agent ran the session
	 * @return the running session's handle
	 * @throws NullPointerException if {@code request} or {@code role} are null
	 * @throws IllegalArgumentException if {@code role} is blank
	 * @throws IOException if an earlier record could not be written or the session cannot start
	 */
	public SessionHandle start(SessionRequest request, String role, String agent) throws IOException
	{
		requireThat(request, "request").isNotNull();
		requireThat(role, "role").isNotBlank();
		recorder.check();
		return record(delegate.start(request), request, role, agent);
	}

	/**
	 * Starts recording a session that started.
	 *
	 * @param handle the session
	 * @param request the request that started the session
	 * @param role the role that the record names, or {@code null} for the request's role
	 * @param agent the agent that the record names, or {@code null} to look up the role's agent
	 * @return {@code handle}
	 */
	private SessionHandle record(SessionHandle handle, SessionRequest request, String role, String agent)
	{
		TrialProfile profile = request.profile();
		String recordedRole = role;
		if (recordedRole == null)
			recordedRole = request.role().label();
		String recordedAgent = agent;
		if (role == null && request.role() != SessionRole.TRIAL)
		{
			try
			{
				Optional<RoleAgentResolution> roleAgent = delegate.roleAgent(request);
				if (roleAgent.isPresent())
				{
					profile = roleAgent.get().profile();
					recordedAgent = roleAgent.get().agent();
				}
			}
			catch (IOException _)
			{
				// The session already started, so only its record falls back to the request's profile.
			}
		}
		recorder.track(handle, new SessionUsageRecord(harness, stage, recordedRole, recordedAgent, null,
			profile.model(), profile.effort(), null));
		return handle;
	}

	@Override
	public Optional<RoleAgentResolution> roleAgent(SessionRequest request) throws IOException
	{
		return delegate.roleAgent(request);
	}

	@Override
	public TrialProfile effectiveProfile(SessionRequest request) throws IOException
	{
		return delegate.effectiveProfile(request);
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
		recorder.check();
		return record(delegate.startTrial(request, requestId, claim), request, null, null);
	}

	@Override
	public SessionHandle startContractAuthor(SessionRequest request, UUID requestId, Optional<RetainedTrialClaim> claim)
		throws IOException
	{
		recorder.check();
		return record(delegate.startContractAuthor(request, requestId, claim), request, null, null);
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
		return "RecordedSessions[" + delegate + "]";
	}
}
