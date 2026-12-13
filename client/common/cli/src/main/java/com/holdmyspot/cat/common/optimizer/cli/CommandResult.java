package com.holdmyspot.cat.common.optimizer.cli;

import tools.jackson.databind.node.ObjectNode;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.execution.DeliveryReport;
import com.holdmyspot.cat.common.optimizer.report.PromptCertificationStatus;
import com.holdmyspot.cat.common.optimizer.report.Continuation;
import com.holdmyspot.cat.common.optimizer.report.StatusReport;

import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * What a command tells the host agent: a campaign's status, or the prompt certification history of a target that has no
 * campaign.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param status the campaign's status after the command, or {@code null} if the result reports a prompt certification
 *   record
 * @param promptCertification the prompt certification history of a target that has no campaign, or {@code null} if the
 *   result reports a campaign
 * @param harness the harness that started the campaign, or {@code null} if the result reports a prompt certification
 *   record
 * @param proposalFile the file that holds the rendered proposal that the user must review, or {@code null} if the
 *   command presents none
 * @param delivery the delivery that the command attempted, or {@code null} if it attempted none
 * @param message a notice for the user that the status does not carry, or {@code null} if there is none
 * @param backgroundResult the durable final background response, or null for a live report
 * @param notices the lines that follow the status's summary, such as the removal of a campaign's files or a warning
 *   that a removal failed
 */
public record CommandResult(StatusReport status, PromptCertificationStatus promptCertification, Harness harness,
	Path proposalFile, DeliveryReport delivery, String message, List<String> notices,
	ObjectNode backgroundResult)
{
	/**
	 * Creates a result without a saved background response.
	 *
	 * @param status the campaign status
	 * @param promptCertification the target's history when no campaign is reported
	 * @param harness the campaign harness
	 * @param proposalFile the proposal to present
	 * @param delivery the delivery result
	 * @param message the command message
	 * @param notices the command notices
	 */
	public CommandResult(StatusReport status, PromptCertificationStatus promptCertification, Harness harness,
		Path proposalFile, DeliveryReport delivery, String message, List<String> notices)
	{
		this(status, promptCertification, harness, proposalFile, delivery, message, notices, null);
	}

	/**
	 * Creates a result.
	 *
	 * @param status the campaign's status after the command, or {@code null} if the result reports a prompt certification
	 *   record
	 * @param promptCertification the prompt certification history of a target that has no campaign, or {@code null} if
	 *   the result reports a campaign
	 * @param harness the harness that started the campaign, or {@code null} if the result reports a prompt certification
	 *   record
	 * @param proposalFile the file that holds the rendered proposal that the user must review, or {@code null} if the
	 *   command presents none
	 * @param delivery the delivery that the command attempted, or {@code null} if it attempted none
	 * @param message a notice for the user that the status does not carry, or {@code null} if there is none
	 * @param backgroundResult the durable final background response, or null for a live report
	 * @param notices the lines that follow the status's summary
	 * @throws NullPointerException if {@code notices} is null or contains null, or if {@code status} is present and
	 *   {@code harness} is null
	 * @throws IllegalArgumentException if {@code status} and {@code promptCertification} are both present, or both are
	 *   null without a saved background response; if a
	 *   prompt certification record comes with a harness, a proposal file or a delivery; or if {@code message} or a
	 *   notice is blank
	 */
	public CommandResult
	{
		if (status != null && promptCertification != null ||
			status == null && promptCertification == null && backgroundResult == null)
		{
			throw new IllegalArgumentException("A result reports either a campaign's status or a prompt certification " +
				"record. status: " + status + ", prompt certification: " + promptCertification);
		}
		if (status != null)
			requireThat(harness, "harness").isNotNull();
		else
		{
			requireThat(harness, "harness").isNull();
			requireThat(proposalFile, "proposalFile").isNull();
			requireThat(delivery, "delivery").isNull();
		}
		if (message != null)
			requireThat(message, "message").isNotBlank();
		requireThat(notices, "notices").isNotNull();
		for (String notice : notices)
			requireThat(notice, "notice").isNotBlank();
		notices = List.copyOf(notices);
	}

	/**
	 * Creates a result that reports a campaign and carries no notices.
	 *
	 * @param status the campaign's status after the command
	 * @param harness the harness that started the campaign
	 * @param proposalFile the file that holds the rendered proposal that the user must review, or {@code null} if the
	 *   command presents none
	 * @param delivery the delivery that the command attempted, or {@code null} if it attempted none
	 * @param message a notice for the user that the status does not carry, or {@code null} if there is none
	 * @throws NullPointerException if {@code status} or {@code harness} are null
	 * @throws IllegalArgumentException if {@code message} is blank
	 */
	public CommandResult(StatusReport status, Harness harness, Path proposalFile, DeliveryReport delivery,
		String message)
	{
		this(requireStatus(status), null, harness, proposalFile, delivery, message, List.of());
	}

	/**
	 * Returns a campaign's status, which a campaign result requires.
	 *
	 * @param status the status
	 * @return {@code status}
	 * @throws NullPointerException if {@code status} is null
	 */
	private static StatusReport requireStatus(StatusReport status)
	{
		requireThat(status, "status").isNotNull();
		return status;
	}

	/**
	 * Returns a result that carries only a campaign's status.
	 *
	 * @param status the campaign's status
	 * @param harness the harness that started the campaign
	 * @return the result
	 * @throws NullPointerException if any argument is null
	 */
	public static CommandResult of(StatusReport status, Harness harness)
	{
		return new CommandResult(status, harness, null, null, null);
	}

	/**
	 * Returns a result that reports the prompt certification history of a target that has no campaign.
	 *
	 * @param promptCertification the latest record of each harness with its applicability, and the earlier records
	 * @return the result
	 * @throws NullPointerException if {@code promptCertification} is null
	 */
	public static CommandResult of(PromptCertificationStatus promptCertification)
	{
		requireThat(promptCertification, "promptCertification").isNotNull();
		return new CommandResult(null, promptCertification, null, null, null, null, List.of());
	}

	/**
	 * Returns this result with more notices after its own. A result that presents a proposal also appends them to
	 * its message, because the host shows the proposal instead of the summary.
	 *
	 * @param added the notices to add
	 * @return the result
	 * @throws NullPointerException if {@code added} is null or contains null
	 * @throws IllegalArgumentException if a notice is blank
	 */
	public CommandResult withNotices(List<String> added)
	{
		requireThat(added, "added").isNotNull();
		if (added.isEmpty())
			return this;
		List<String> combined = new ArrayList<>(notices);
		combined.addAll(added);
		String combinedMessage = message;
		if (proposalFile != null)
		{
			String lines = String.join("\n", added);
			if (combinedMessage == null)
				combinedMessage = lines;
			else
				combinedMessage += "\n" + lines;
		}
		return new CommandResult(status, promptCertification, harness, proposalFile, delivery, combinedMessage, combined,
			backgroundResult);
	}

	/**
	 * Returns this result with another continuation, which says what the caller may do next for the campaign.
	 *
	 * @param continuation what the caller may do next
	 * @return the result
	 * @throws NullPointerException if {@code continuation} is null, or the result reports no campaign's status
	 */
	public CommandResult withContinuation(Continuation continuation)
	{
		requireThat(status, "status").isNotNull();
		return new CommandResult(status.withContinuation(continuation), promptCertification, harness, proposalFile,
			delivery, message, notices, backgroundResult);
	}

	/**
	 * Returns the summary that the user reads: the status's summary followed by each notice on its own line.
	 *
	 * @param zone the user's time zone, in which the summary shows times
	 * @return the summary text
	 * @throws NullPointerException if {@code zone} is null
	 */
	public String summary(ZoneId zone)
	{
		requireThat(zone, "zone").isNotNull();
		String summary;
		if (backgroundResult != null)
			summary = backgroundResult.path("summary").asString();
		else if (status != null)
			summary = status.summary(zone);
		else
			summary = promptCertification.summary();
		if (notices.isEmpty())
			return summary;
		return summary + "\n" + String.join("\n", notices);
	}
}
