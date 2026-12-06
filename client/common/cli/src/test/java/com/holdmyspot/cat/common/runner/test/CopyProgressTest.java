package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.runner.CopyProgress;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the progress records of a copy of a session's results.
 */
public final class CopyProgressTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public CopyProgressTest()
	{
	}

	/**
	 * Verifies that a copy that ends within the first report's delay writes no record and has no summary, so that the
	 * copies that no requester notices change nothing that a requester reads.
	 */
	// Requirement: R-I121
	@Test
	public void quickCopyReportsNothing()
	{
		ManualClock clock = new ManualClock(Instant.EPOCH);
		List<String> records = new ArrayList<>();
		CopyProgress progress = new CopyProgress(JSON, CopyProgress.SERVER, clock, records::add);
		progress.copied(10);
		clock.advance(CopyProgress.FIRST_REPORT.minusMillis(1));
		progress.copied(20);

		Optional<CopyProgress.Summary> summary = progress.finish();

		requireThat(records, "records").isEmpty();
		requireThat(summary, "summary").isEmpty();
		requireThat(progress.failure(), "failure").isEmpty();
	}

	/**
	 * Verifies that a long copy reports once it has run for the first report's delay, then at most once per interval,
	 * then once more when it ends, and that its summary counts every file and byte.
	 *
	 * @throws IOException if a record cannot be read
	 */
	// Requirement: R-I121
	@Test
	public void longCopyReportsAtIntervalsAndAtItsEnd() throws IOException
	{
		ManualClock clock = new ManualClock(Instant.EPOCH);
		List<String> records = new ArrayList<>();
		CopyProgress progress = new CopyProgress(JSON, CopyProgress.LAUNCHER, clock, records::add);
		clock.advance(CopyProgress.FIRST_REPORT);
		progress.copied(100);
		clock.advance(CopyProgress.REPORT_INTERVAL.minusSeconds(1));
		progress.copied(200);
		clock.advance(Duration.ofSeconds(1));
		progress.copied(300);
		clock.advance(Duration.ofSeconds(2));

		Optional<CopyProgress.Summary> summary = progress.finish();

		requireThat(records.size(), "records.size()").isEqualTo(3);
		JsonNode first = JSON.readTree(records.get(0));
		requireThat(first.path("type").asString(), "first.type").isEqualTo(CopyProgress.RECORD_TYPE);
		requireThat(first.path("copier").asString(), "first.copier").isEqualTo(CopyProgress.LAUNCHER);
		requireThat(first.path("files").asLong(), "first.files").isEqualTo(1L);
		requireThat(first.path("bytes").asLong(), "first.bytes").isEqualTo(100L);
		requireThat(first.path("seconds").asLong(), "first.seconds").isEqualTo(5L);
		requireThat(first.path("done").asBoolean(true), "first.done").isFalse();
		JsonNode second = JSON.readTree(records.get(1));
		requireThat(second.path("files").asLong(), "second.files").isEqualTo(3L);
		requireThat(second.path("seconds").asLong(), "second.seconds").isEqualTo(35L);
		JsonNode last = JSON.readTree(records.get(2));
		requireThat(last.path("done").asBoolean(false), "last.done").isTrue();
		requireThat(last.path("bytes").asLong(), "last.bytes").isEqualTo(600L);
		requireThat(last.path("seconds").asLong(), "last.seconds").isEqualTo(37L);
		requireThat(summary, "summary").isEqualTo(Optional.of(new CopyProgress.Summary(CopyProgress.LAUNCHER, 3, 600,
			37)));
	}

	/**
	 * Verifies that a record that cannot be written stops the records without stopping the count, and that the copy
	 * reports the failure.
	 */
	// Requirement: R-I121
	@Test
	public void unwritableRecordStopsRecords()
	{
		ManualClock clock = new ManualClock(Instant.EPOCH);
		List<String> attempts = new ArrayList<>();
		CopyProgress progress = new CopyProgress(JSON, CopyProgress.SERVER, clock, record ->
		{
			attempts.add(record);
			throw new IOException("full disk");
		});
		clock.advance(CopyProgress.FIRST_REPORT);
		progress.copied(1);
		clock.advance(CopyProgress.REPORT_INTERVAL);
		progress.copied(1);

		Optional<CopyProgress.Summary> summary = progress.finish();

		requireThat(attempts.size(), "attempts.size()").isEqualTo(1);
		requireThat(progress.failure().map(Throwable::getMessage), "failure").isEqualTo(Optional.of("full disk"));
		requireThat(summary, "summary").isEqualTo(Optional.of(new CopyProgress.Summary(CopyProgress.SERVER, 2, 2,
			35)));
	}

	/**
	 * Verifies that a summary survives its JSON form and that a summary with an unknown field is rejected.
	 *
	 * @throws IOException if the summary cannot be read
	 */
	// Requirement: R-I121
	@Test
	public void summaryRoundTripsAndRejectsUnknownFields() throws IOException
	{
		CopyProgress.Summary summary = new CopyProgress.Summary(CopyProgress.SERVER, 431_766, 7_652_225_962L, 636);

		requireThat(CopyProgress.Summary.fromJson(summary.toJson(JSON)), "read").isEqualTo(summary);
		JsonNode extra = summary.toJson(JSON).put("reason", "slow");
		expectThrows(IOException.class, () -> CopyProgress.Summary.fromJson(extra));
	}
}
