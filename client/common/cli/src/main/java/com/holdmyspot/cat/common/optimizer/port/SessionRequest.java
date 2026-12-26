package com.holdmyspot.cat.common.optimizer.port;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFiles;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.evidence.EvidencePrompt;

import com.holdmyspot.cat.common.runner.TrialPluginInput;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * What a nested session needs in order to start.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param role the kind of work that the session performs
 * @param part the part of the contract whose content the session may read: {@link Part#HELD_OUT} for formal and
 *   baseline trials and for evaluators, which are denied nothing, and {@link Part#DEVELOPMENT} for every other
 *   session, which is denied reading every held-out location
 * @param source the directory that the session works in
 * @param turns the complete turn sequence, sent one turn at a time
 * @param readOnly paths that the session may read but never write, such as an evaluator's evidence
 * @param timeLimit how long the session may run before its remaining turns are abandoned
 * @param profile the model and reasoning effort that the session starts under: a trial's cell profile, or the role
 *   profile for the contract author, evaluator and prompt author. It names both, so the session never runs under the
 *   harness's default model or effort.
 * @param files the files that the workspace receives on top of {@code source} before the first turn: a trial's
 *   workspace files, or the contract author's draft directory; {@link TestWorkspace#NONE} for every other session
 * @param followUp chooses up to {@link FollowUp#maxTurns()} turns to send after the last of {@code turns}, each from
 *   the replies so far; each of those turns gets a time limit of its own as long as {@code timeLimit}. Empty to end
 *   the session after {@code turns}.
 * @param controlSource {@code true} if the session is a trial that runs on the control source, where the target prompt
 *   file is empty; the harness then loads no other instruction file in its place
 * @param extraPermissions the writes and hosts that the session's commands need beyond what its harness needs, which
 *   the session gets when its parent's sandbox allows them and otherwise cannot start; {@link ExtraPermissions#NONE}
 *   if the session needs none
 * @param turnObserver observes completed turns and may end a trial before its remaining turns
 * @param evidencePrompt renders the first turn with the paths offered by the runner, when it stages read-only evidence
 * @param pluginInputs the ordered trial plugin directories and any exact source identifiers; empty for other sessions
 * @param answerSchema the JSON schema, as compact JSON text of one object, that the session's harness holds each
 *   answer of the session to, so that the model cannot end a turn with an answer that the schema refuses; empty to
 *   leave the answers free
 * @param heldOutResults {@code true} if the session keeps its results in the held-out results folder, which every
 *   session of the held-out part does, and which a session of the development part does when its prompt or its answer
 *   holds content that no session that shapes a candidate may read; such a session stays denied reading held-out
 *   content
 */
public record SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
	Duration timeLimit, TrialProfile profile, WorkspaceFiles files,
	Optional<FollowUp> followUp, boolean controlSource, ExtraPermissions extraPermissions,
	Optional<TurnObserver> turnObserver, Optional<EvidencePrompt> evidencePrompt, List<TrialPluginInput> pluginInputs,
	Optional<String> answerSchema, boolean heldOutResults)
{
	/**
	 * Creates a request whose workspace receives no files.
	 *
	 * @param role the kind of work that the session performs
	 * @param part the part of the contract whose content the session may read
	 * @param source the directory that the session works in
	 * @param turns the complete turn sequence, sent one turn at a time
	 * @param readOnly paths that the session may read but never write, such as an evaluator's evidence
	 * @param timeLimit how long the session may run before its remaining turns are abandoned
	 * @param profile the model and reasoning effort that the session starts under
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code turns} is empty, if {@code timeLimit} is not positive, if an evaluator's
	 *   {@code part} is not {@link Part#HELD_OUT}, or if the {@code part} of a trial failure classifier, a prompt
	 *   approach ranker, a prompt author, the contract author, an evaluator trials author, an assertion rewriter or an
	 *   altered text author is not {@link Part#DEVELOPMENT}
	 */
	public SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
		Duration timeLimit, TrialProfile profile)
	{
		this(role, part, source, turns, readOnly, timeLimit, profile, TestWorkspace.NONE);
	}

	/**
	 * Creates a request that installs no plugin.
	 *
	 * @param role the kind of work that the session performs
	 * @param part the part of the contract whose content the session may read
	 * @param source the directory that the session works in
	 * @param turns the complete turn sequence, sent one turn at a time
	 * @param readOnly paths that the session may read but never write, such as an evaluator's evidence
	 * @param timeLimit how long the session may run before its remaining turns are abandoned
	 * @param profile the model and reasoning effort that the session starts under
	 * @param files the files that the workspace receives on top of {@code source} before the first turn
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code turns} is empty, if {@code timeLimit} is not positive, if an evaluator's
	 *   {@code part} is not {@link Part#HELD_OUT}, if the {@code part} of a trial failure classifier, a prompt approach
	 *   ranker, a prompt author, the contract author, an evaluator trials author, an assertion rewriter or an
	 *   altered text author is not {@link Part#DEVELOPMENT}, or if a session other than a
	 *   trial or the contract author receives files
	 */
	public SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
		Duration timeLimit, TrialProfile profile, WorkspaceFiles files)
	{
		this(role, part, source, turns, readOnly, timeLimit, profile, files, List.of());
	}

	/**
	 * Creates a request that ends after its listed turns.
	 *
	 * @param role the kind of work that the session performs
	 * @param part the part of the contract whose content the session may read
	 * @param source the directory that the session works in
	 * @param turns the complete turn sequence, sent one turn at a time
	 * @param readOnly paths that the session may read but never write, such as an evaluator's evidence
	 * @param timeLimit how long the session may run before its remaining turns are abandoned
	 * @param profile the model and reasoning effort that the session starts under
	 * @param files the files that the workspace receives on top of {@code source} before the first turn
	 * @param plugins the plugin directories that a trial installs, and no other plugin
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code turns} is empty, if {@code timeLimit} is not positive, if an evaluator's
	 *   {@code part} is not {@link Part#HELD_OUT}, if the {@code part} of a trial failure classifier, a prompt approach
	 *   ranker, a prompt author, the contract author, an evaluator trials author, an assertion rewriter, an
	 *   altered text author or an evaluator refusal analyst is not {@link Part#DEVELOPMENT}, if a session other than a
	 *   trial or the contract author receives files, or if a session other than a trial installs plugins
	 */
	public SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
		Duration timeLimit, TrialProfile profile, WorkspaceFiles files, List<Path> plugins)
	{
		this(role, part, source, turns, readOnly, timeLimit, profile, files, plugins, Optional.empty());
	}

	/**
	 * Creates a request that does not run on the control source.
	 *
	 * @param role the kind of work that the session performs
	 * @param part the part of the contract whose content the session may read
	 * @param source the directory that the session works in
	 * @param turns the complete turn sequence, sent one turn at a time
	 * @param readOnly paths that the session may read but never write, such as an evaluator's evidence
	 * @param timeLimit how long the session may run before its remaining turns are abandoned
	 * @param profile the model and reasoning effort that the session starts under
	 * @param files the files that the workspace receives on top of {@code source} before the first turn
	 * @param plugins the plugin directories that a trial installs, and no other plugin
	 * @param followUp chooses the turns to send after the last of {@code turns}
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code turns} is empty, if {@code timeLimit} is not positive, if an evaluator's
	 *   {@code part} is not {@link Part#HELD_OUT}, if the {@code part} of a trial failure classifier, a prompt approach
	 *   ranker, a prompt author, the contract author, an evaluator trials author, an assertion rewriter, an
	 *   altered text author or an evaluator refusal analyst is not {@link Part#DEVELOPMENT}, if a session other than a
	 *   trial or the contract author receives files, or if a session other than a trial installs plugins
	 */
	public SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
		Duration timeLimit, TrialProfile profile, WorkspaceFiles files, List<Path> plugins,
		Optional<FollowUp> followUp)
	{
		this(role, part, source, turns, readOnly, timeLimit, profile, files, plugins, followUp, false);
	}

	/**
	 * Creates a request that asks for no extra permissions.
	 *
	 * @param role the kind of work that the session performs
	 * @param part the part of the contract whose content the session may read
	 * @param source the directory that the session works in
	 * @param turns the complete turn sequence, sent one turn at a time
	 * @param readOnly paths that the session may read but never write, such as an evaluator's evidence
	 * @param timeLimit how long the session may run before its remaining turns are abandoned
	 * @param profile the model and reasoning effort that the session starts under
	 * @param files the files that the workspace receives on top of {@code source} before the first turn
	 * @param plugins the plugin directories that a trial installs, and no other plugin
	 * @param followUp chooses the turns to send after the last of {@code turns}
	 * @param controlSource {@code true} if the session is a trial that runs on the control source
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if the arguments are not a valid request, as the canonical constructor reports
	 */
	public SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
		Duration timeLimit, TrialProfile profile, WorkspaceFiles files, List<Path> plugins,
		Optional<FollowUp> followUp, boolean controlSource)
	{
		this(role, part, source, turns, readOnly, timeLimit, profile, files, plugins, followUp, controlSource,
			ExtraPermissions.NONE, Optional.empty());
	}

	/**
	 * Creates a request.
	 *
	 * @param role the kind of work that the session performs
	 * @param part the part of the contract whose content the session may read
	 * @param source the directory that the session works in
	 * @param turns the complete turn sequence, sent one turn at a time
	 * @param readOnly paths that the session may read but never write, such as an evaluator's evidence
	 * @param timeLimit how long the session may run before its remaining turns are abandoned
	 * @param profile the model and reasoning effort that the session starts under
	 * @param files the files that the workspace receives on top of {@code source} before the first turn
	 * @param followUp chooses the turns to send after the last of {@code turns}
	 * @param controlSource {@code true} if the session is a trial that runs on the control source
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what its harness needs
	 * @param turnObserver observes completed trial turns
	 * @param evidencePrompt the optional first turn whose evidence paths the runner supplies
	 * @param pluginInputs the ordered trial plugin inputs
	 * @param answerSchema the JSON schema that the session's harness holds each answer to, or empty for none
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code turns} is empty, if {@code timeLimit} is not positive, if an evaluator's
	 *   {@code part} is not {@link Part#HELD_OUT}, if the {@code part} of a trial failure classifier, a prompt approach
	 *   ranker, a prompt author, the contract author, an evaluator trials author, an assertion rewriter, an
	 *   altered text author or an evaluator refusal analyst is not {@link Part#DEVELOPMENT}, if a session other than a
	 *   trial or the contract author receives files, if a session other than a trial installs plugins, if a session
	 *   other than a trial runs on the control source, if {@code profile} does not name both a model and an effort, or
	 *   if {@code answerSchema} is blank
	 */
	public SessionRequest
	{
		requireThat(role, "role").isNotNull();
		requireThat(part, "part").isNotNull();
		Part rolePart = switch (role)
		{
			case TRIAL -> part;
			case EVALUATOR -> Part.HELD_OUT;
			case TRIAL_FAILURE_CLASSIFIER, PROMPT_APPROACH_RANKER, PROMPT_AUTHOR, CONTRACT_AUTHOR, EVALUATOR_TRIALS_AUTHOR,
				ASSERTION_REWRITER, ALTERED_TEXT_AUTHOR, EVALUATOR_REFUSAL_ANALYST -> Part.DEVELOPMENT;
		};
		if (part != rolePart)
			throw new IllegalArgumentException("A " + role + " session reads the " + rolePart + " part, not " + part);
		requireThat(source, "source").isNotNull();
		requireThat(turns, "turns").isNotEmpty();
		requireThat(readOnly, "readOnly").isNotNull();
		requireThat(timeLimit, "timeLimit").isNotNull();
		requireThat(timeLimit.isPositive(), "timeLimit.isPositive").isTrue();
		requireThat(profile, "profile").isNotNull();
		requireThat(profile.isComplete(), "profile.isComplete()").withContext(profile, "profile").isTrue();
		requireThat(files, "files").isNotNull();
		requireThat(pluginInputs, "pluginInputs").isNotNull();
		requireThat(followUp, "followUp").isNotNull();
		requireThat(extraPermissions, "extraPermissions").isNotNull();
		requireThat(turnObserver, "turnObserver").isNotNull();
		requireThat(evidencePrompt, "evidencePrompt").isNotNull();
		requireThat(answerSchema, "answerSchema").isNotNull();
		if (answerSchema.isPresent())
			requireThat(answerSchema.get(), "answerSchema").isNotBlank();
		heldOutResults = heldOutResults || part == Part.HELD_OUT;
		if (turnObserver.isPresent() && role != SessionRole.TRIAL)
			throw new IllegalArgumentException("Only a trial session may end early");
		if (role != SessionRole.TRIAL && role != SessionRole.CONTRACT_AUTHOR && !files.isEmpty())
			throw new IllegalArgumentException("A " + role + " session receives no files");
		if (role != SessionRole.TRIAL && !pluginInputs.isEmpty())
			throw new IllegalArgumentException("A " + role + " session installs no plugin");
		if (role != SessionRole.TRIAL && controlSource)
			throw new IllegalArgumentException("A " + role + " session does not run on the control source");
		turns = List.copyOf(turns);
		pluginInputs = List.copyOf(pluginInputs);
		readOnly = List.copyOf(readOnly);
	}

	/**
	 * Creates a request that leaves the session's answers free.
	 *
	 * @param role the kind of work that the session performs
	 * @param part the part of the contract whose content the session may read
	 * @param source the directory that the session works in
	 * @param turns the complete turn sequence, sent one turn at a time
	 * @param readOnly paths that the session may read but never write, such as an evaluator's evidence
	 * @param timeLimit how long the session may run before its remaining turns are abandoned
	 * @param profile the model and reasoning effort that the session starts under
	 * @param files the files that the workspace receives on top of {@code source} before the first turn
	 * @param followUp chooses the turns to send after the last of {@code turns}
	 * @param controlSource {@code true} if the session is a trial that runs on the control source
	 * @param extraPermissions the writes and hosts that the session's commands need beyond what its harness needs
	 * @param turnObserver observes completed trial turns
	 * @param evidencePrompt the optional first turn whose evidence paths the runner supplies
	 * @param pluginInputs the ordered trial plugin inputs
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if the arguments are not a valid request, as the canonical constructor reports
	 */
	public SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
		Duration timeLimit, TrialProfile profile, WorkspaceFiles files, Optional<FollowUp> followUp,
		boolean controlSource, ExtraPermissions extraPermissions, Optional<TurnObserver> turnObserver,
		Optional<EvidencePrompt> evidencePrompt, List<TrialPluginInput> pluginInputs)
	{
		this(role, part, source, turns, readOnly, timeLimit, profile, files, followUp, controlSource, extraPermissions,
			turnObserver, evidencePrompt, pluginInputs, Optional.empty(), false);
	}

	/** Creates a request with exact trial plugin inputs and default extra permissions. */
	public SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
		Duration timeLimit, TrialProfile profile, WorkspaceFiles files, Optional<FollowUp> followUp,
		boolean controlSource, List<TrialPluginInput> pluginInputs)
	{
		this(role, part, source, turns, readOnly, timeLimit, profile, files, followUp, controlSource,
			ExtraPermissions.NONE, Optional.empty(), Optional.empty(), pluginInputs);
	}

	/** Creates a request with path-only plugin inputs. */
	public SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
		Duration timeLimit, TrialProfile profile, WorkspaceFiles files, List<Path> plugins,
		Optional<FollowUp> followUp, boolean controlSource, ExtraPermissions extraPermissions,
		Optional<TurnObserver> turnObserver, Optional<EvidencePrompt> evidencePrompt)
	{
		this(role, part, source, turns, readOnly, timeLimit, profile, files, followUp, controlSource,
			extraPermissions, turnObserver, evidencePrompt, TrialPluginInput.unbound(plugins));
	}

	/** Creates a request whose turns do not depend on where the runner offers evidence. */
	public SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
		Duration timeLimit, TrialProfile profile, WorkspaceFiles files, List<Path> plugins,
		Optional<FollowUp> followUp, boolean controlSource, ExtraPermissions extraPermissions,
		Optional<TurnObserver> turnObserver)
	{
		this(role, part, source, turns, readOnly, timeLimit, profile, files, plugins, followUp, controlSource,
			extraPermissions, turnObserver, Optional.empty());
	}

	/** Creates a request without a completed-turn observer. */
	public SessionRequest(SessionRole role, Part part, Path source, List<String> turns, List<Path> readOnly,
		Duration timeLimit, TrialProfile profile, WorkspaceFiles files, List<Path> plugins,
		Optional<FollowUp> followUp, boolean controlSource, ExtraPermissions extraPermissions)
	{
		this(role, part, source, turns, readOnly, timeLimit, profile, files, plugins, followUp, controlSource,
			extraPermissions, Optional.empty());
	}

	/**
	 * Returns this request with other extra permissions.
	 *
	 * @param permissions the writes and hosts that the session's commands need beyond what its harness needs
	 * @return the updated request
	 * @throws NullPointerException if {@code permissions} is null
	 */
	public SessionRequest withExtraPermissions(ExtraPermissions permissions)
	{
		return new SessionRequest(role, part, source, turns, readOnly, timeLimit, profile, files, followUp,
			controlSource, permissions, turnObserver, evidencePrompt, pluginInputs, answerSchema, heldOutResults);
	}

	/**
	 * Returns this request with a follow-up that chooses the turns to send after its last listed turn.
	 *
	 * @param next chooses the turns to send after the last of the request's turns
	 * @return the updated request
	 * @throws NullPointerException if {@code next} is null
	 */
	public SessionRequest withFollowUp(FollowUp next)
	{
		requireThat(next, "next").isNotNull();
		return new SessionRequest(role, part, source, turns, readOnly, timeLimit, profile, files, Optional.of(next),
			controlSource, extraPermissions, turnObserver, evidencePrompt, pluginInputs, answerSchema, heldOutResults);
	}

	/**
	 * Returns this request with the profile selected for its role.
	 *
	 * @param selectedProfile the selected model and effort
	 * @return the updated request
	 * @throws NullPointerException if {@code selectedProfile} is null
	 */
	public SessionRequest withProfile(TrialProfile selectedProfile)
	{
		return new SessionRequest(role, part, source, turns, readOnly, timeLimit, selectedProfile, files, followUp,
			controlSource, extraPermissions, turnObserver, evidencePrompt, pluginInputs, answerSchema, heldOutResults);
	}

	/** Returns this request with a completed-turn observer. */
	public SessionRequest withTurnObserver(TurnObserver observer)
	{
		return new SessionRequest(role, part, source, turns, readOnly, timeLimit, profile, files, followUp,
			controlSource, extraPermissions, Optional.of(observer), evidencePrompt, pluginInputs, answerSchema,
			heldOutResults);
	}

	/**
	 * Returns this request with a first turn that can render the runner's offered evidence paths.
	 *
	 * @param prompt the template and inputs for the first turn
	 * @return the updated request
	 * @throws NullPointerException if {@code prompt} is null
	 */
	public SessionRequest withEvidencePrompt(EvidencePrompt prompt)
	{
		return new SessionRequest(role, part, source, turns, readOnly, timeLimit, profile, files, followUp,
			controlSource, extraPermissions, turnObserver, Optional.of(prompt), pluginInputs, answerSchema,
			heldOutResults);
	}

	/**
	 * Returns this request with a JSON schema that the session's harness holds each answer of the session to.
	 *
	 * @param schema the schema, as compact JSON text of one object
	 * @return the updated request
	 * @throws NullPointerException     if {@code schema} is null
	 * @throws IllegalArgumentException if {@code schema} is blank
	 */
	public SessionRequest withAnswerSchema(String schema)
	{
		requireThat(schema, "schema").isNotBlank();
		return new SessionRequest(role, part, source, turns, readOnly, timeLimit, profile, files, followUp,
			controlSource, extraPermissions, turnObserver, evidencePrompt, pluginInputs, Optional.of(schema),
			heldOutResults);
	}

	/**
	 * Returns this request for a session that keeps its results in the held-out results folder, because its prompt or
	 * its answer holds content that no session that shapes a candidate may read.
	 *
	 * @return the updated request
	 */
	public SessionRequest withHeldOutResults()
	{
		return new SessionRequest(role, part, source, turns, readOnly, timeLimit, profile, files, followUp,
			controlSource, extraPermissions, turnObserver, evidencePrompt, pluginInputs, answerSchema, true);
	}

	/**
	 * Returns the plugin paths in launch order.
	 *
	 * @return the staged plugin directories
	 */
	public List<Path> plugins()
	{
		return pluginInputs.stream().map(TrialPluginInput::path).toList();
	}
}
