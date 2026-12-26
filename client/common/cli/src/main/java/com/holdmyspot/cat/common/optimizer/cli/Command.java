package com.holdmyspot.cat.common.optimizer.cli;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTestInit;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * One command that the {@code prompt-optimizer} launcher accepts, after {@link Commands#parse(List)} has
 * validated its arguments.
 */
public sealed interface Command
{
	/**
	 * Runs a validated command without a foreground slice.
	 *
	 * @param command the command to run
	 */
	record Background(Command command) implements Command
	{
		/**
		 * Creates the command.
		 *
		 * @param command the validated command
		 */
		public Background
		{
			requireThat(command, "command").isNotNull();
			if (!(command instanceof Start || command instanceof Continue || command instanceof RequestChanges ||
				command instanceof Decide || command instanceof ResolveConflict))
				throw new IllegalArgumentException("This command cannot run in the background");
		}
	}

	/**
	 * Starts the campaign for a target, or resumes the target's resumable campaign.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param target              the prompt file or prompt system, as the user wrote it
	 * @param ceiling             the maximum simultaneous nested sessions of a new campaign, from 1 to 16
	 * @param goal                what the user wants the target to achieve, in the user's own words, or {@code null}
	 *   if the user stated no goal
	 * @param extraPermissions    the file that lists the writes and hosts that every session of a new campaign needs
	 *   beyond its own, as the user wrote it, or {@code null} if the user named none
	 * @param evaluationHarnesses the requested evaluation harnesses, or empty to use the campaign's recorded
	 *   harnesses on resume or the owning harness for a new campaign
	 */
	record Start(Path target, int ceiling, String goal, Path extraPermissions, Set<Harness> evaluationHarnesses)
		implements Command
	{
		/**
		 * Creates the command with default evaluation harnesses.
		 *
		 * @param target           the prompt file or prompt system, as the user wrote it
		 * @param ceiling          the maximum simultaneous nested sessions of a new campaign, from 1 to 16
		 * @param goal             what the user wants the target to achieve, in the user's own words, or {@code null}
		 *   if the user stated no goal
		 * @param extraPermissions the file of extra permissions, or {@code null} if the user named none
		 * @throws NullPointerException     if {@code target} is null
		 * @throws IllegalArgumentException if {@code ceiling} is outside [1, {@value Campaign#MAXIMUM_CEILING}] or
		 *   {@code goal} is blank
		 */
		public Start(Path target, int ceiling, String goal, Path extraPermissions)
		{
			this(target, ceiling, goal, extraPermissions, Set.of());
		}

		/**
		 * Creates the command.
		 *
		 * @param target              the prompt file or prompt system, as the user wrote it
		 * @param ceiling             the maximum simultaneous nested sessions of a new campaign, from 1 to 16
		 * @param goal                what the user wants the target to achieve, in the user's own words, or
		 *   {@code null} if the user stated no goal
		 * @param extraPermissions    the file of extra permissions, or {@code null} if the user named none
		 * @param evaluationHarnesses the requested evaluation harnesses, or empty to use the campaign default
		 * @throws NullPointerException     if a required argument or an evaluation harness is null
		 * @throws IllegalArgumentException if {@code ceiling} is outside [1, {@value Campaign#MAXIMUM_CEILING}] or
		 *   {@code goal} is blank
		 */
		public Start
		{
			requireThat(target, "target").isNotNull();
			requireThat(ceiling, "ceiling").isBetween(1, true, Campaign.MAXIMUM_CEILING, true);
			if (goal != null)
				requireThat(goal, "goal").isNotBlank();
			evaluationHarnesses = Set.copyOf(evaluationHarnesses);
		}
	}

	/**
	 * Advances a campaign for one slice.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param campaign the campaign's identifier
	 */
	record Continue(String campaign) implements Command
	{
		/**
		 * Creates the command.
		 *
		 * @param campaign the campaign's identifier
		 * @throws NullPointerException if {@code campaign} is null
		 */
		public Continue
		{
			requireThat(campaign, "campaign").isNotNull();
		}
	}

	/**
	 * Reports a campaign, or the prompt certification history of a target that has no campaign, without changing it.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param subject the campaign's identifier or the target
	 */
	record Status(String subject) implements Command
	{
		/**
		 * Creates the command.
		 *
		 * @param subject the campaign's identifier or the target
		 * @throws NullPointerException if {@code subject} is null
		 */
		public Status
		{
			requireThat(subject, "subject").isNotNull();
		}
	}

	/**
	 * Confirms the campaign's current proposal with the prompt certification scope that the user chose.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param campaign the campaign's identifier
	 * @param proposalId the ID of the proposal that the user reviewed
	 * @param scope the prompt certification scope
	 */
	record Approve(String campaign, String proposalId, PromptCertificationScope scope) implements Command
	{
		/**
		 * Creates the command.
		 *
		 * @param campaign the campaign's identifier
		 * @param proposalId the ID of the proposal that the user reviewed
		 * @param scope the prompt certification scope
		 * @throws NullPointerException if any of the arguments are null
		 */
		public Approve
		{
			requireThat(campaign, "campaign").isNotNull();
			requireThat(proposalId, "proposalId").isNotNull();
			requireThat(scope, "scope").isNotNull();
		}
	}

	/**
	 * Regenerates the proposal from the user's feedback.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param campaign the campaign's identifier
	 * @param feedback the user's feedback
	 */
	record RequestChanges(String campaign, String feedback) implements Command
	{
		/**
		 * Creates the command.
		 *
		 * @param campaign the campaign's identifier
		 * @param feedback the user's feedback
		 * @throws NullPointerException if any argument is null
		 * @throws IllegalArgumentException if {@code feedback} is blank
		 */
		public RequestChanges
		{
			requireThat(campaign, "campaign").isNotNull();
			requireThat(feedback, "feedback").isNotBlank();
		}
	}

	/**
	 * Passes the user's answer to a pending decision back to the campaign.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param campaign the campaign's identifier
	 * @param choice the choice
	 * @param attempt the prompt certification index that {@link Choice#KEEP_IMPROVEMENT} names, otherwise 0
	 * @param reviewPoint the review point that {@link Choice#MORE_EVIDENCE} names, otherwise 0
	 */
	record Decide(String campaign, Choice choice, int attempt, int reviewPoint) implements Command
	{
		/**
		 * Creates the command.
		 *
		 * @param campaign the campaign's identifier
		 * @param choice the choice
		 * @param attempt the prompt certification index that {@link Choice#KEEP_IMPROVEMENT} names, otherwise 0
		 * @param reviewPoint the review point that {@link Choice#MORE_EVIDENCE} names, otherwise 0
		 * @throws NullPointerException if {@code campaign} or {@code choice} are null
		 */
		public Decide
		{
			requireThat(campaign, "campaign").isNotNull();
			requireThat(choice, "choice").isNotNull();
		}
	}

	/**
	 * Selects a numbered resolution of the conflict currently awaiting the user's answer.
	 *
	 * @param campaign the campaign's identifier
	 * @param resolution the 1-based resolution position
	 */
	record ResolveConflict(String campaign, int resolution) implements Command
	{
		/**
		 * Creates the command.
		 *
		 * @param campaign the campaign's identifier
		 * @param resolution the 1-based resolution position
		 * @throws NullPointerException if {@code campaign} is null
		 * @throws IllegalArgumentException if {@code resolution} is not positive
		 */
		public ResolveConflict
		{
			requireThat(campaign, "campaign").isNotNull();
			requireThat(resolution, "resolution").isPositive();
		}
	}

	/**
	 * Ends a campaign, keeping its history and spent allowance.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param campaign the campaign's identifier
	 */
	record Stop(String campaign) implements Command
	{
		/**
		 * Creates the command.
		 *
		 * @param campaign the campaign's identifier
		 * @throws NullPointerException if {@code campaign} is null
		 */
		public Stop
		{
			requireThat(campaign, "campaign").isNotNull();
		}
	}

	/**
	 * A contract tool, which a contract author session runs while it writes the proposal file and the draft
	 * directory. A contract tool needs no campaign and no harness.
	 */
	sealed interface ContractTool extends Command permits ContractCheck, ContractInit, ContractWorkspace
	{
	}

	/**
	 * Checks a contract author session's proposal file and draft directory as CAT does when the session ends.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param context the context file that CAT wrote into the session's project
	 */
	record ContractCheck(Path context) implements ContractTool
	{
		/**
		 * Creates the command.
		 *
		 * @param context the context file that CAT wrote into the session's project
		 * @throws NullPointerException if {@code context} is null
		 */
		public ContractCheck
		{
			requireThat(context, "context").isNotNull();
		}
	}

	/**
	 * Creates a new prompt test's directory and workspace links in a contract author session's draft directory.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param context       the context file that CAT wrote into the session's project
	 * @param testDirectory the new prompt test's directory, relative to the draft directory
	 * @param links         the workspace links to create, in the order given
	 */
	record ContractInit(Path context, Path testDirectory, List<PromptTestInit.Link> links)
		implements ContractTool
	{
		/**
		 * Creates the command.
		 *
		 * @param context       the context file that CAT wrote into the session's project
		 * @param testDirectory the new prompt test's directory, relative to the draft directory
		 * @param links         the workspace links to create
		 * @throws NullPointerException if any of the arguments are null
		 */
		public ContractInit
		{
			requireThat(context, "context").isNotNull();
			requireThat(testDirectory, "testDirectory").isNotNull();
			requireThat(links, "links").isNotNull();
			links = List.copyOf(links);
		}
	}

	/**
	 * Writes the workspace files of one test case of a prompt test in a contract author session's draft directory.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 *
	 * @param context       the context file that CAT wrote into the session's project
	 * @param testDirectory the prompt test's directory, relative to the draft directory
	 * @param testCase      the test case's number, counted from 1 in the test's values file
	 * @param output        the new directory to write to
	 */
	record ContractWorkspace(Path context, Path testDirectory, int testCase, Path output) implements ContractTool
	{
		/**
		 * Creates the command.
		 *
		 * @param context       the context file that CAT wrote into the session's project
		 * @param testDirectory the prompt test's directory, relative to the draft directory
		 * @param testCase      the test case's number, counted from 1 in the test's values file
		 * @param output        the new directory to write to
		 * @throws NullPointerException     if any of the arguments are null
		 * @throws IllegalArgumentException if {@code testCase} is not positive
		 */
		public ContractWorkspace
		{
			requireThat(context, "context").isNotNull();
			requireThat(testDirectory, "testDirectory").isNotNull();
			requireThat(testCase, "testCase").isPositive();
			requireThat(output, "output").isNotNull();
		}
	}
}
