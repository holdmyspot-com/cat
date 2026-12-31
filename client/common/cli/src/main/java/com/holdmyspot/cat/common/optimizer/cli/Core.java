package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;

/**
 * What the commands call. Each method implements one {@link Command} on already validated input.
 * <p>
 * A method that throws {@link CommandRefusedException} has changed nothing.
 */
public interface Core
{
	/**
	 * Validates launcher inputs before the core performs any campaign work.
	 *
	 * @param command the parsed command
	 * @throws CommandRefusedException if its environment or paths cannot be trusted
	 * @throws IOException if validation cannot read its sources
	 */
	default void validate(Command command) throws CommandRefusedException, IOException
	{
	}

	/**
	 * A validated command whose result is stored before the background exit notice.
	 */
	@FunctionalInterface
	interface Operation
	{
		/**
		 * Executes the command.
		 *
		 * @return the command's result
		 * @throws CommandRefusedException if the command is refused
		 * @throws IOException if storage fails
		 * @throws InterruptedException if waiting is interrupted
		 */
		CommandResult run() throws CommandRefusedException, IOException, InterruptedException;
	}

	/**
	 * Runs a command without a slice budget.
	 *
	 * @param operation the command
	 * @return the command's result
	 * @throws CommandRefusedException if background execution is unavailable
	 * @throws IOException if storage fails
	 * @throws InterruptedException if waiting is interrupted
	 */
	default CommandResult background(Operation operation)
		throws CommandRefusedException, IOException, InterruptedException
	{
		throw new CommandRefusedException("Background execution is unavailable. Use foreground slices.");
	}

	/**
	 * Starts a campaign with the default ceiling of 8, or resumes the target's resumable campaign.
	 *
	 * @param target the prompt file or prompt system
	 * @return the result, which presents the proposal that awaits confirmation
	 * @throws NullPointerException if {@code target} is null
	 * @throws CommandRefusedException if no request server serves the host session, the current harness cannot deny
	 *   its sessions reads of held-out content, the other harness started the target's campaign, another process runs
	 *   the target's campaign, the target is not in the project, the base worktree has uncommitted changes, or a
	 *   workspace file of a prompt test of the proposal to present collides with a file that every trial receives, in
	 *   which case the campaign stores that proposal without presenting it
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	default CommandResult start(Path target) throws CommandRefusedException, IOException, InterruptedException
	{
		return start(target, Campaign.DEFAULT_CEILING);
	}

	/**
	 * Starts a campaign with the selected ceiling, or resumes the target's resumable campaign with its stored ceiling.
	 *
	 * @param target the prompt file or prompt system
	 * @param ceiling the maximum simultaneous nested sessions of a new campaign, from 1 to 16
	 * @return the result, which presents the proposal that awaits confirmation
	 * @throws NullPointerException if {@code target} is null
	 * @throws IllegalArgumentException if {@code ceiling} is outside [1, {@value Campaign#MAXIMUM_CEILING}]
	 * @throws CommandRefusedException if no request server serves the host session, the current harness cannot deny
	 *   its sessions reads of held-out content, the other harness started the target's campaign, another process runs
	 *   the target's campaign, the target is not in the project, the base worktree has uncommitted changes, or a
	 *   workspace file of a prompt test of the proposal to present collides with a file that every trial receives, in
	 *   which case the campaign stores that proposal without presenting it
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	default CommandResult start(Path target, int ceiling)
		throws CommandRefusedException, IOException, InterruptedException
	{
		return start(target, ceiling, null);
	}

	/**
	 * Starts a campaign with the selected ceiling and the user's goal, or resumes the target's resumable campaign with
	 * its stored ceiling and goal.
	 *
	 * @param target the prompt file or prompt system
	 * @param ceiling the maximum simultaneous nested sessions of a new campaign, from 1 to 16
	 * @param goal what the user wants the target to achieve, in the user's own words, or {@code null} if the user
	 *   stated no goal
	 * @return the result, which presents the proposal that awaits confirmation
	 * @throws NullPointerException if {@code target} is null
	 * @throws IllegalArgumentException if {@code ceiling} is outside [1, {@value Campaign#MAXIMUM_CEILING}] or
	 *   {@code goal} is blank
	 * @throws CommandRefusedException as {@link #start(Path, int, String, Path)} refuses
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	default CommandResult start(Path target, int ceiling, String goal)
		throws CommandRefusedException, IOException, InterruptedException
	{
		return start(target, ceiling, goal, null);
	}

	/**
	 * Starts a campaign with the selected ceiling, the user's goal and the permissions that its sessions need beyond
	 * their own, or resumes the target's resumable campaign with its stored ceiling, goal and permissions.
	 *
	 * @param target the prompt file or prompt system
	 * @param ceiling the maximum simultaneous nested sessions of a new campaign, from 1 to 16
	 * @param goal what the user wants the target to achieve, in the user's own words, which a new campaign stores and
	 *   gives to the contract author, or {@code null} if the user stated no goal. A resumed campaign refuses a goal
	 *   that differs from its own.
	 * @param extraPermissions the JSON file that lists the absolute paths that the commands of the campaign's
	 *   sessions may write and the hosts that they may reach, which a new campaign reads once and stores with
	 *   its header, and applies to every session it starts, or {@code null} if the sessions need nothing extra. A
	 *   resumed campaign refuses a file whose permissions differ from its own.
	 * @return the result, which presents the proposal that awaits confirmation
	 * @throws NullPointerException if {@code target} is null
	 * @throws IllegalArgumentException if {@code ceiling} is outside [1, {@value Campaign#MAXIMUM_CEILING}] or
	 *   {@code goal} is blank
	 * @throws CommandRefusedException if no request server serves the host session, the current harness cannot deny
	 *   its sessions reads of held-out content, the other harness started the target's campaign, another process runs
	 *   the target's campaign, the target is not in the project, the base worktree has uncommitted changes, the file of
	 *   extra permissions is missing or invalid, the resumed campaign's goal or extra permissions differ from the
	 *   ones named, or a workspace file of a prompt test of the proposal to present collides with a file that every
	 *   trial receives, in which case the campaign stores that proposal without presenting it
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	default CommandResult start(Path target, int ceiling, String goal, Path extraPermissions)
		throws CommandRefusedException, IOException, InterruptedException
	{
		return start(target, ceiling, goal, extraPermissions, Set.of());
	}

	/**
	 * Starts or resumes a campaign with an optional explicit choice of evaluation harnesses.
	 *
	 * @param target the prompt file or prompt system
	 * @param ceiling the maximum simultaneous nested sessions of a new campaign
	 * @param goal the user's goal for a new campaign, or {@code null} if the user stated none
	 * @param extraPermissions the file of extra permissions for a new campaign, or {@code null} for none
	 * @param evaluationHarnesses the requested harnesses, or an empty set to use the starting harness for a new
	 *   campaign and the recorded harnesses for a resumed campaign. A set that differs from a cancelled campaign's
	 *   starts a new campaign, as a goal that differs does, and closes the cancelled campaign.
	 * @return the campaign result
	 * @throws NullPointerException if {@code target} or {@code evaluationHarnesses} are null, or if the set
	 *   contains a null entry
	 * @throws IllegalArgumentException if the ceiling is out of range or a supplied goal is blank
	 * @throws CommandRefusedException as {@link #start(Path, int, String, Path)} refuses, or if the requested
	 *   harnesses differ from the recorded harnesses of the resumable campaign that is not cancelled, or cannot
	 *   evaluate the target
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	CommandResult start(Path target, int ceiling, String goal, Path extraPermissions,
		Set<Harness> evaluationHarnesses) throws CommandRefusedException, IOException, InterruptedException;

	/**
	 * Advances a campaign for one slice.
	 *
	 * @param campaign the campaign's identifier
	 * @return the result, which reports the campaign as busy without changing it if another process runs it
	 * @throws CommandRefusedException if no request server serves the host session, the campaign does not exist, the
	 *   other harness started it, or {@link #start(Path)} would refuse the proposal to present for its workspace files
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits
	 */
	CommandResult continueCampaign(String campaign) throws CommandRefusedException, IOException, InterruptedException;

	/**
	 * Reports a campaign without changing it. Either harness may report any campaign.
	 * <p>
	 * {@code subject} names a campaign by its identifier or by its target. A target resolves as {@code start}
	 * resolves it. A target reports its resumable campaign; otherwise its prompt certification history, if any, and
	 * whether each harness's latest record still applies; otherwise its latest campaign.
	 *
	 * @param subject the campaign's identifier, or a target
	 * @return the result
	 * @throws CommandRefusedException if no campaign has the identifier and the target has neither a campaign nor a
	 *   prompt certification record, or if the target lies outside the project
	 * @throws IOException if the store, the record or the prompt files cannot be read
	 */
	CommandResult status(String subject) throws CommandRefusedException, IOException;

	/**
	 * Confirms the campaign's current proposal with a prompt certification scope, if it is the proposal that the user
	 * reviewed.
	 *
	 * @param campaign the campaign's identifier
	 * @param proposalId the ID on the first line of the proposal that the user reviewed
	 * @param scope the prompt certification scope
	 * @return the result
	 * @throws NullPointerException if {@code proposalId} or {@code scope} are null
	 * @throws CommandRefusedException if the campaign does not exist, the other harness started it, another process
	 *   runs it, it has no proposal to confirm, {@code proposalId} does not name its current proposal, or the proposal
	 *   cannot be confirmed with {@code scope}
	 * @throws IOException if the store or the workspace fails
	 */
	CommandResult approve(String campaign, String proposalId, PromptCertificationScope scope)
		throws CommandRefusedException, IOException;

	/**
	 * Regenerates the proposal from the user's feedback. When the contract author does not derive a revised contract
	 * of a confirmed campaign, the command retries the derivation up to 3 times. If every try fails, the campaign
	 * keeps the feedback and offers {@link Choice#RETRY} and {@link Choice#STOP}, and {@code status} reports
	 * {@code awaiting_user}.
	 *
	 * @param campaign the campaign's identifier
	 * @param feedback the user's feedback
	 * @return the result, which presents the regenerated proposal
	 * @throws CommandRefusedException if the campaign does not exist, the other harness started it, another process
	 *   runs it, its state does not permit a revision, or no request server serves the host session, in which case
	 *   the campaign is unchanged. Also if {@link #start(Path)} would refuse the regenerated proposal for its
	 *   workspace files
	 * @throws IOException if the store, the workspace or a session fails
	 * @throws InterruptedException if the thread is interrupted while it waits for a session
	 */
	CommandResult requestChanges(String campaign, String feedback)
		throws CommandRefusedException, IOException, InterruptedException;

	/**
	 * Passes the user's answer to a pending decision back to the campaign. A choice that ends the campaign delivers
	 * the selected candidate, or the prompt tests of the incumbent that the user kept.
	 *
	 * @param campaign the campaign's identifier
	 * @param choice the choice
	 * @param attempt the prompt certification index that {@link Choice#KEEP_IMPROVEMENT} names, otherwise 0
	 * @param reviewPoint the review point that {@link Choice#MORE_EVIDENCE} names, otherwise 0
	 * @return the result
	 * @throws CommandRefusedException if the campaign does not exist, the other harness started it, another process
	 *   runs it, the choice is not one that the campaign offers now, or {@link #start(Path)} would refuse the proposal
	 *   that the choice presents for its workspace files
	 * @throws IOException if the store, the workspace or the delivery fails
	 * @throws InterruptedException if the thread is interrupted while the delivery waits for the campaign's sessions
	 */
	CommandResult decide(String campaign, Choice choice, int attempt, int reviewPoint)
		throws CommandRefusedException, IOException, InterruptedException;

	/**
	 * Records a resolution of the current conflict. After the final conflict's choice, regenerates the proposal
	 * from every chosen resolution, awaiting confirmation. If the contract author does not derive it, the failure
	 * handling of {@link #requestChanges} applies.
	 *
	 * @param campaign the campaign's identifier
	 * @param resolution the 1-based position among the current conflict's resolutions
	 * @return the next conflict's status, or the revised proposal
	 * @throws CommandRefusedException if another process runs the campaign, the campaign does not offer this
	 *   resolution now, or the resolution is the final one and no request server serves the host session, in which
	 *   case the campaign is unchanged. Also if the resolution is the final one and {@link #start(Path)} would refuse
	 *   the regenerated proposal for its workspace files
	 * @throws IOException if the store, workspace or session fails
	 * @throws InterruptedException if derivation is interrupted
	 */
	CommandResult resolveConflict(String campaign, int resolution)
		throws CommandRefusedException, IOException, InterruptedException;

	/**
	 * Ends a campaign, keeping its history and spent allowance. A campaign that is already cancelled stays as it is:
	 * the command changes nothing, starts no session and reports that the campaign is already cancelled.
	 *
	 * @param campaign the campaign's identifier
	 * @return the result
	 * @throws CommandRefusedException if the campaign does not exist, the other harness started it, another process
	 *   runs it, or it is neither active nor cancelled
	 * @throws IOException if the store or the workspace fails
	 */
	CommandResult stop(String campaign) throws CommandRefusedException, IOException;
}
