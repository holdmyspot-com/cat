package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Thrown when CAT cannot establish a session's sandbox policy safely, so that it starts no child session for that
 * session. The caller shows the user {@link #messageFor(String)}, which says what failed and how to fix it.
 */
public final class PolicyRefusal extends Exception
{
	private static final long serialVersionUID = 1L;
	/**
	 * What failed, as a clause without a final period.
	 */
	private final String reason;
	/**
	 * What the user does to fix it, as one or more sentences without the last one's final period.
	 */
	private final String fix;
	/**
	 * The path that the session's commands may write, which CAT does not trust for that reason, or {@code null} when
	 * the refusal concerns no such path.
	 */
	private final transient Path source;

	/**
	 * Creates a refusal that concerns no path that the session's commands may write.
	 *
	 * @param reason what failed, as a clause without a final period, such as "the session's settings file
	 *               {@code /p/settings.json} cannot be parsed"
	 * @param fix    what the user does to fix it, as one or more sentences without the last one's final period
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if any of the arguments are blank
	 */
	public PolicyRefusal(String reason, String fix)
	{
		super(reason + ". " + fix + ".");
		requireThat(reason, "reason").isNotBlank();
		requireThat(fix, "fix").isNotBlank();
		this.reason = reason;
		this.fix = fix;
		this.source = null;
	}

	/**
	 * Creates a refusal of a path that the session's commands may write.
	 *
	 * @param reason what failed, as a clause without a final period
	 * @param fix    what the user does to fix it, as one or more sentences without the last one's final period
	 * @param source the absolute path that the session's commands may write
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code reason} or {@code fix} are blank, or {@code source} is relative
	 */
	public PolicyRefusal(String reason, String fix, Path source)
	{
		super(reason + ". " + fix + ".");
		requireThat(reason, "reason").isNotBlank();
		requireThat(fix, "fix").isNotBlank();
		requireThat(source, "source").isAbsolute();
		this.reason = reason;
		this.fix = fix;
		this.source = source;
	}

	/**
	 * Returns what failed.
	 *
	 * @return a clause without a final period
	 */
	public String reason()
	{
		return reason;
	}

	/**
	 * Returns what the user does to fix it.
	 *
	 * @return one or more sentences without the last one's final period
	 */
	public String fix()
	{
		return fix;
	}

	/**
	 * Returns the path that the session's commands may write, which CAT does not trust for that reason.
	 *
	 * @return the absolute path, or empty when the refusal concerns no such path
	 */
	public Optional<Path> source()
	{
		return Optional.ofNullable(source);
	}

	/**
	 * Returns this refusal with another fix.
	 *
	 * @param fix what the user does to fix it, as one or more sentences without the last one's final period
	 * @return the refusal, with the same reason and path
	 * @throws NullPointerException     if {@code fix} is null
	 * @throws IllegalArgumentException if {@code fix} is blank
	 */
	public PolicyRefusal withFix(String fix)
	{
		PolicyRefusal refusal;
		if (source == null)
			refusal = new PolicyRefusal(reason, fix);
		else
			refusal = new PolicyRefusal(reason, fix, source);
		refusal.initCause(this);
		return refusal;
	}

	/**
	 * Returns this refusal with another account of what failed.
	 *
	 * @param reason what failed, as a clause without a final period
	 * @return the refusal, with the same fix and path
	 * @throws NullPointerException     if {@code reason} is null
	 * @throws IllegalArgumentException if {@code reason} is blank
	 */
	PolicyRefusal withReason(String reason)
	{
		PolicyRefusal refusal;
		if (source == null)
			refusal = new PolicyRefusal(reason, fix);
		else
			refusal = new PolicyRefusal(reason, fix, source);
		refusal.initCause(this);
		return refusal;
	}

	/**
	 * Returns the message that tells the user why CAT starts no child session and how to fix it.
	 *
	 * @param harnessName the name of the parent session's harness as the user knows it, such as a product name
	 * @return the message
	 * @throws NullPointerException     if {@code harnessName} is null
	 * @throws IllegalArgumentException if {@code harnessName} is blank
	 */
	public String messageFor(String harnessName)
	{
		requireThat(harnessName, "harnessName").isNotBlank();
		return "CAT cannot start the session: it cannot read this " + harnessName + " session's sandbox policy " +
			"safely: " + reason + ". " + fix + ".";
	}
}
