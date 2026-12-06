package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reports how far a copy of a session's results has come while it lasts, so that a requester that waits for the end of
 * a session whose results take minutes to copy sees the copy advance instead of a session that writes nothing. A copy
 * that ends within {@link #FIRST_REPORT} reports nothing. A longer one writes a {@value #RECORD_TYPE} record once it
 * has run that long, then at most once every {@link #REPORT_INTERVAL}, and a last record with {@code "done": true} when
 * it ends, such as
 * <pre>{@code
 * {"type":"results_copy","copier":"server","files":1200,"bytes":2000000,"seconds":35,"done":false}
 * }</pre>
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe.
 */
public final class CopyProgress
{
	/**
	 * How long a copy runs before it reports its progress. A copy that ends sooner is not one that a requester waits for.
	 */
	public static final Duration FIRST_REPORT = Duration.ofSeconds(5);
	/**
	 * The least time between two progress records of one copy, which keeps a copy of hundreds of thousands of files to a
	 * few records a minute.
	 */
	public static final Duration REPORT_INTERVAL = Duration.ofSeconds(30);
	/**
	 * The {@code type} of a progress record.
	 */
	public static final String RECORD_TYPE = "results_copy";
	/**
	 * The copier that copies a requested session's nested session into its response: the session's request server, or
	 * the runner of the nested session that requested it.
	 */
	public static final String SERVER = "server";
	/**
	 * The copier that copies a response's results copy into its launch's results folder.
	 */
	public static final String LAUNCHER = "launcher";
	/**
	 * Every copier that reports progress.
	 */
	private static final Set<String> COPIERS = Set.of(SERVER, LAUNCHER);
	private final JsonMapper json;
	private final String copier;
	private final InstantSource clock;
	private final Sink sink;
	/**
	 * When the copy started.
	 */
	private final Instant start;
	/**
	 * The earliest time at which the next progress record is written.
	 */
	private Instant nextReport;
	/**
	 * The number of files copied so far.
	 */
	private long files;
	/**
	 * The number of bytes copied so far.
	 */
	private long bytes;
	/**
	 * Indicates whether the copy has written a progress record.
	 */
	private boolean reported;
	/**
	 * The failure that stopped the progress records, or empty while they can be written.
	 */
	private Optional<IOException> failure = Optional.empty();

	/**
	 * Starts timing a copy.
	 *
	 * @param json   writes the progress records
	 * @param copier the copier that makes the copy, {@value #SERVER} or {@value #LAUNCHER}
	 * @param clock  times the copy
	 * @param sink   receives each progress record, one line of JSON without its line terminator
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code copier} is neither {@value #SERVER} nor {@value #LAUNCHER}
	 */
	public CopyProgress(JsonMapper json, String copier, InstantSource clock, Sink sink)
	{
		requireThat(json, "json").isNotNull();
		requireCopier(copier);
		requireThat(clock, "clock").isNotNull();
		requireThat(sink, "sink").isNotNull();
		this.json = json;
		this.copier = copier;
		this.clock = clock;
		this.sink = sink;
		this.start = clock.instant();
		this.nextReport = start.plus(FIRST_REPORT);
	}

	/**
	 * Checks that a copier is one that reports progress.
	 *
	 * @param copier the copier
	 * @throws NullPointerException     if {@code copier} is null
	 * @throws IllegalArgumentException if {@code copier} is neither {@value #SERVER} nor {@value #LAUNCHER}
	 */
	private static void requireCopier(String copier)
	{
		requireThat(copier, "copier").isNotNull();
		if (!COPIERS.contains(copier))
			throw new IllegalArgumentException("A copier is " + SERVER + " or " + LAUNCHER + ": " + copier);
	}

	/**
	 * Returns a progress that reports nothing, for a copy that no requester waits for.
	 *
	 * @return the progress
	 */
	static CopyProgress silent()
	{
		return new CopyProgress(JsonMapper.builder().build(), SERVER, InstantSource.fixed(Instant.EPOCH), _ ->
		{
		});
	}

	/**
	 * Counts a file that the copy has copied, and writes a progress record when one is due.
	 *
	 * @param size the size of the file in bytes
	 * @throws IllegalArgumentException if {@code size} is negative
	 */
	public void copied(long size)
	{
		requireThat(size, "size").isNotNegative();
		files += 1;
		bytes += size;
		Instant now = clock.instant();
		if (now.isBefore(nextReport))
			return;
		write(now, false);
		reported = true;
		nextReport = now.plus(REPORT_INTERVAL);
	}

	/**
	 * Ends the copy's progress: a copy that has reported its progress writes its last record.
	 *
	 * @return the copy's summary if it reported its progress, or empty if it ended within {@link #FIRST_REPORT}
	 */
	public Optional<Summary> finish()
	{
		if (!reported)
			return Optional.empty();
		Instant now = clock.instant();
		write(now, true);
		return Optional.of(new Summary(copier, files, bytes, Duration.between(start, now).toSeconds()));
	}

	/**
	 * Returns why the progress records stopped.
	 *
	 * @return the failure that stopped the progress records, or empty if every record was written
	 */
	public Optional<IOException> failure()
	{
		return failure;
	}

	/**
	 * Writes a progress record, unless an earlier one could not be written.
	 *
	 * @param now  the time of the record
	 * @param done indicates whether the copy has ended
	 */
	private void write(Instant now, boolean done)
	{
		if (failure.isPresent())
			return;
		ObjectNode record = json.createObjectNode().put("type", RECORD_TYPE).put("copier", copier).
			put("files", files).put("bytes", bytes).put("seconds", Duration.between(start, now).toSeconds()).
			put("done", done);
		try
		{
			sink.accept(record.toString());
		}
		catch (IOException e)
		{
			// The copy itself goes on, because the requester needs the results more than their progress; the copier
			// reports the failure once the copy ends
			failure = Optional.of(e);
		}
	}

	/**
	 * Receives progress records.
	 */
	@FunctionalInterface
	public interface Sink
	{
		/**
		 * Receives a progress record.
		 *
		 * @param record the record, one line of JSON without its line terminator
		 * @throws IOException if the record cannot be written
		 */
		void accept(String record) throws IOException;
	}

	/**
	 * How long a copy that reported its progress took, which the response and the receipt state as the reason why the
	 * session's end waited for it.
	 *
	 * @param copier  the copier that made the copy, {@value #SERVER} or {@value #LAUNCHER}
	 * @param files   the number of files copied
	 * @param bytes   the number of bytes copied
	 * @param seconds the whole seconds that the copy took
	 */
	public record Summary(String copier, long files, long bytes, long seconds)
	{
		/**
		 * Creates a summary.
		 *
		 * @param copier  the copier that made the copy, {@value #SERVER} or {@value #LAUNCHER}
		 * @param files   the number of files copied
		 * @param bytes   the number of bytes copied
		 * @param seconds the whole seconds that the copy took
		 * @throws NullPointerException     if {@code copier} is null
		 * @throws IllegalArgumentException if {@code copier} is neither {@value #SERVER} nor {@value #LAUNCHER}, or a
		 *                                  count is negative
		 */
		public Summary
		{
			requireCopier(copier);
			requireThat(files, "files").isNotNegative();
			requireThat(bytes, "bytes").isNotNegative();
			requireThat(seconds, "seconds").isNotNegative();
		}

		/**
		 * Reads a summary that a response or a receipt holds.
		 *
		 * @param value the summary's JSON object
		 * @return the summary
		 * @throws NullPointerException if {@code value} is null
		 * @throws IOException          if {@code value} is not an object with exactly the fields {@code copier},
		 *                              {@code files}, {@code bytes} and {@code seconds}, of a known copier and
		 *                              counts that are not negative
		 */
		public static Summary fromJson(JsonNode value) throws IOException
		{
			requireThat(value, "value").isNotNull();
			Set<String> fields = Set.of("copier", "files", "bytes", "seconds");
			if (!value.isObject() || !new HashSet<>(value.propertyNames()).equals(fields))
			{
				throw new IOException("A results copy summary has other fields than copier, files, bytes and seconds: " +
					value);
			}
			String copier = value.path("copier").asString("");
			if (!COPIERS.contains(copier))
				throw new IOException("A results copy summary names an unknown copier: " + value);
			for (String count : Set.of("files", "bytes", "seconds"))
			{
				if (!value.path(count).canConvertToLong() || !value.path(count).isIntegralNumber() ||
					value.path(count).asLong() < 0)
				{
					throw new IOException("A results copy summary's " + count + " is not a count: " + value);
				}
			}
			return new Summary(copier, value.path("files").asLong(), value.path("bytes").asLong(),
				value.path("seconds").asLong());
		}

		/**
		 * Returns the summary as a JSON object.
		 *
		 * @param json creates the object
		 * @return the object, with the fields {@code copier}, {@code files}, {@code bytes} and {@code seconds}
		 * @throws NullPointerException if {@code json} is null
		 */
		public ObjectNode toJson(JsonMapper json)
		{
			requireThat(json, "json").isNotNull();
			return json.createObjectNode().put("copier", copier).put("files", files).put("bytes", bytes).
				put("seconds", seconds);
		}
	}
}
