package com.holdmyspot.cat.common.installer.engine.internal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Describes a failure in the text of an installer result, including a failure whose exception has no message.
 */
public final class FailureText
{
	/**
	 * Prevents instantiation.
	 */
	private FailureText()
	{
	}

	/**
	 * Describes a failure. A failure that has a message is described by that message. Otherwise the description names
	 * the failure's type and the types of its causes, up to the first cause that has a message, which ends the
	 * description. A cause without a message whose type is that of the failure it causes adds nothing and is left out.
	 * For example, the JDK's HTTP client reports a host name that cannot be resolved as a {@code ConnectException}
	 * without a message, caused by another such {@code ConnectException}, caused by an
	 * {@code UnresolvedAddressException}; it is described as
	 * {@code ConnectException caused by UnresolvedAddressException}.
	 *
	 * @param failure the failure
	 * @return the description, which is never blank
	 * @throws NullPointerException if {@code failure} is null
	 */
	public static String describe(Throwable failure)
	{
		requireThat(failure, "failure").isNotNull();

		String message = failure.getMessage();
		if (message != null && !message.isBlank())
			return message;
		List<String> parts = new ArrayList<>();
		Class<?> previous = null;
		Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Throwable current = failure; current != null && seen.add(current); current = current.getCause())
		{
			// An anonymous class has an empty simple name
			String name = current.getClass().getSimpleName();
			if (name.isEmpty())
				name = current.getClass().getName();
			String text = current.getMessage();
			if (text != null && !text.isBlank())
			{
				parts.add(name + ": " + text);
				break;
			}
			if (current.getClass() != previous)
				parts.add(name);
			previous = current.getClass();
		}
		return String.join(" caused by ", parts);
	}
}
