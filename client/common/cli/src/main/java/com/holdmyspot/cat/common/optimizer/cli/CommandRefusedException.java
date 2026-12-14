package com.holdmyspot.cat.common.optimizer.cli;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * Thrown when a command is well-formed but the campaign's state or binding does not permit it. A command that throws
 * this exception has changed nothing.
 * <p>
 * A refusal is a state conflict when the command does not apply to the campaign as it is now: the campaign's stored
 * state does not offer what the command chooses, another session or harness owns the campaign, or another process
 * holds it. The caller then acted on a view of the campaign that no longer holds, and only such a refusal shows the
 * campaign's current decision. Every other refusal, such as a request server that does not run, leaves the campaign
 * as the caller last saw it.
 */
public final class CommandRefusedException extends Exception
{
	@java.io.Serial
	private static final long serialVersionUID = 1L;

	/**
	 * A refusal that a caller can act on without interpreting the message.
	 */
	enum Reason
	{
		/**
		 * The target has neither a campaign nor delivered prompt certification history.
		 */
		NO_CAMPAIGN_OR_CERTIFICATION_RECORD,
		/**
		 * A selected harness or its trial configuration cannot be used.
		 */
		HARNESS_UNAVAILABLE,
		/**
		 * A selected harness's loader, profile or runtime changed after the proposal.
		 */
		HARNESS_CONDITIONS_CHANGED
	}

	private final Reason reason;
	private final boolean stateConflict;
	private final transient CommandResult current;

	/**
	 * Creates the exception.
	 *
	 * @param message why the command is refused and what the user can do instead
	 */
	public CommandRefusedException(String message)
	{
		this(message, null, null);
	}

	/**
	 * Creates the exception.
	 *
	 * @param message why the command is refused and what the user can do instead
	 * @param cause the failure that makes the command impossible
	 */
	public CommandRefusedException(String message, Throwable cause)
	{
		this(message, cause, null);
	}

	/**
	 * Creates a refusal with an optional machine-readable reason.
	 *
	 * @param message why the command is refused and what the user can do instead
	 * @param cause the underlying failure, or `null` if there is none
	 * @param reason the reason that the caller can act on, or `null` if there is none
	 */
	CommandRefusedException(String message, Throwable cause, Reason reason)
	{
		this(message, cause, reason, false, null);
	}

	/**
	 * Creates a refusal.
	 *
	 * @param message       why the command is refused and what the user can do instead
	 * @param cause         the underlying failure, or `null` if there is none
	 * @param reason        the reason that the caller can act on, or `null` if there is none
	 * @param stateConflict {@code true} if the command does not apply to the campaign as it is now
	 * @param current       the status of the campaign that the command named, or `null` if the refusal shows none
	 */
	private CommandRefusedException(String message, Throwable cause, Reason reason, boolean stateConflict,
		CommandResult current)
	{
		super(message, cause);
		this.reason = reason;
		this.stateConflict = stateConflict;
		this.current = current;
	}

	/**
	 * Returns this refusal with the status of the campaign that the refused command named, so that the caller follows
	 * what the campaign permits now.
	 *
	 * @param current the campaign's status, read after the command was refused
	 * @return the refusal, whose cause is this exception
	 * @throws NullPointerException if {@code current} is null
	 */
	public CommandRefusedException withCurrent(CommandResult current)
	{
		requireThat(current, "current").isNotNull();
		return new CommandRefusedException(getMessage(), this, reason, stateConflict, current);
	}

	/**
	 * Returns the status of the campaign that the refused command named.
	 *
	 * @return the status, or `null` if the refusal shows none
	 */
	public CommandResult current()
	{
		return current;
	}

	/**
	 * Creates a refusal of a command that does not apply to the campaign as it is now.
	 *
	 * @param message why the command is refused and what the user can do instead
	 * @return the refusal, which is a state conflict
	 */
	static CommandRefusedException stateConflict(String message)
	{
		return new CommandRefusedException(message, null, null, true, null);
	}

	/**
	 * Creates a refusal of a command that does not apply to the campaign as it is now.
	 *
	 * @param message why the command is refused and what the user can do instead
	 * @param cause   the failure that reported that the command does not apply
	 * @return the refusal, which is a state conflict
	 */
	static CommandRefusedException stateConflict(String message, Throwable cause)
	{
		return new CommandRefusedException(message, cause, null, true, null);
	}

	/**
	 * Returns this refusal with notices added to its message, each on its own line after the message.
	 *
	 * @param notices what the user must also be told, such as a cleanup that the command made
	 * @return the refusal, whose cause is this exception
	 * @throws NullPointerException if {@code notices} is null
	 */
	CommandRefusedException withNotices(List<String> notices)
	{
		requireThat(notices, "notices").isNotNull();
		return new CommandRefusedException(getMessage() + "\n" + String.join("\n", notices), this, reason,
			stateConflict, current);
	}

	/**
	 * Indicates whether the command does not apply to the campaign as it is now: its stored state does not offer what
	 * the command chooses, another session or harness owns it, or another process holds it.
	 *
	 * @return {@code true} if the refusal is such a state conflict, or {@code false} if its reason lies outside the
	 *   campaign's state
	 */
	boolean isStateConflict()
	{
		return stateConflict;
	}

	/**
	 * Returns the machine-readable reason, or `null` for an ordinary refusal.
	 *
	 * @return the reason
	 */
	Reason reason()
	{
		return reason;
	}
}
