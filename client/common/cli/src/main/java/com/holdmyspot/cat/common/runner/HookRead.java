package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.time.Duration;
import java.util.Optional;

/**
 * When the steps of one read of a hook's output happened, each counted from the hook's start on a monotonic clock, and
 * how the read ended. A time that never came is empty.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param held        when the reader took hold of the pipe; later than {@code exit}, the reader started late and
 *                    earlier output may be lost
 * @param exit        when CAT saw the hook end
 * @param lastOutput  when the last bytes were read
 * @param endAsked    when CAT asked for the output to end
 * @param end         when the read ended
 * @param endedBy     how the read ended
 * @param waitingFor  what the reader was waiting for, only for an abandoned read
 * @param readerState the letter that the kernel gives for the state of the reader's thread, only for an abandoned read
 *                    on Linux, and empty if it could not be read
 */
public record HookRead(Optional<Duration> held, Duration exit, Optional<Duration> lastOutput,
	Optional<Duration> endAsked, Duration end, EndedBy endedBy, Optional<WaitingFor> waitingFor,
	Optional<String> readerState)
{
	/**
	 * A read is slow when it ends more than this after CAT saw the hook end.
	 */
	private static final Duration SLOW_AFTER_EXIT = Duration.ofSeconds(1);

	/**
	 * Creates the times of a read.
	 *
	 * @param held        when the reader took hold of the pipe
	 * @param exit        when CAT saw the hook end
	 * @param lastOutput  when the last bytes were read
	 * @param endAsked    when CAT asked for the output to end
	 * @param end         when the read ended
	 * @param endedBy     how the read ended
	 * @param waitingFor  what the reader was waiting for
	 * @param readerState the state of the reader's thread
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if a time is negative, if {@code waitingFor} is present for a read that was not
	 *                                  abandoned or absent for one that was, if {@code readerState} is present for a
	 *                                  read that was not abandoned, or if {@code readerState} is blank
	 */
	public HookRead
	{
		requireThat(held, "held").isNotNull();
		requireThat(exit, "exit").isNotNull();
		requireThat(lastOutput, "lastOutput").isNotNull();
		requireThat(endAsked, "endAsked").isNotNull();
		requireThat(end, "end").isNotNull();
		requireThat(endedBy, "endedBy").isNotNull();
		requireThat(waitingFor, "waitingFor").isNotNull();
		requireThat(readerState, "readerState").isNotNull();
		requireNotNegative(exit, "exit");
		requireNotNegative(end, "end");
		held.ifPresent(time -> requireNotNegative(time, "held"));
		lastOutput.ifPresent(time -> requireNotNegative(time, "lastOutput"));
		endAsked.ifPresent(time -> requireNotNegative(time, "endAsked"));
		boolean abandoned = endedBy == EndedBy.ABANDONED;
		if (waitingFor.isPresent() != abandoned)
			throw new IllegalArgumentException("Only an abandoned read, and every one, states what it was waiting for");
		if (readerState.isPresent())
		{
			if (!abandoned)
				throw new IllegalArgumentException("Only an abandoned read states its reader's state");
			requireThat(readerState.get(), "readerState").isNotBlank();
		}
	}

	/**
	 * Indicates whether the read ended more than 1 second after CAT saw the hook end.
	 *
	 * @return {@code true} if it did
	 */
	public boolean isSlow()
	{
		return end.minus(exit).compareTo(SLOW_AFTER_EXIT) > 0;
	}

	/**
	 * Requires that a time does not lie before the hook's start.
	 *
	 * @param time the time since the hook's start
	 * @param name the time's name
	 * @throws IllegalArgumentException if {@code time} is negative
	 */
	private static void requireNotNegative(Duration time, String name)
	{
		if (time.isNegative())
			throw new IllegalArgumentException(name + " lies before the hook's start: " + time);
	}

	/**
	 * How a read ended.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	public enum EndedBy
	{
		/**
		 * Every process closed the pipe.
		 */
		CLOSED,
		/**
		 * CAT read what the pipe held after asking for the end.
		 */
		DRAINED,
		/**
		 * CAT stopped waiting for the reader.
		 */
		ABANDONED
	}

	/**
	 * What the reader of an abandoned read was waiting for.
	 * <p>
	 * <b>Thread Safety:</b> This class is thread-safe.
	 */
	public enum WaitingFor
	{
		/**
		 * The JDK's own reading of the pipe at the hook's exit held the pipe.
		 */
		PIPE,
		/**
		 * A read of a pipe with nothing to read.
		 */
		OUTPUT,
		/**
		 * Any other call on the pipe.
		 */
		CALL
	}
}
