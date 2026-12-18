package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link AuthorSessionRow} and {@link SessionTable}.
 */
public final class AuthorSessionRowTest
{
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public AuthorSessionRowTest()
	{
	}

	/**
	 * Returns a row whose every field is known.
	 *
	 * @param usage the session's token usage
	 * @return the row
	 */
	private static AuthorSessionRow row(Optional<TokenUsage> usage)
	{
		RunContext context = new RunContext("claude", TrialFormat.STORY, 3, "eec925e8d0", "2.1.346 (Claude Code)", 2,
			true);
		SessionSetup setup = new SessionSetup(new TrialProfile("opus", "xhigh"), new TrialProfile("sonnet", "high"),
			"contract-author", "ab".repeat(32));
		SessionMeasure measure = new SessionMeasure(Instant.parse("2026-12-17T10:00:00Z"), 139_700_000_000L,
			SessionOutcome.REFUSED, true, "The evaluator trial 't1' has 2 turns", 45, 61_234, usage,
			"claude-sonnet-5-5", List.of(new RateLimitWindow(0.25, Instant.parse("2026-12-17T15:00:00Z"))));
		return new AuthorSessionRow(context, setup, measure);
	}

	/**
	 * Verifies that a row reads back equal to the row that was written.
	 */
	@Test
	public void jsonRoundTrip()
	{
		// Requirement: R-I217
		AuthorSessionRow row = row(Optional.of(new TokenUsage(35_861, 13_652, 72_017, 14_709)));
		AuthorSessionRow read = AuthorSessionRow.read(json.readTree(json.writeValueAsString(row.toJson(json))));
		requireThat(read, "read").isEqualTo(row);
	}

	/**
	 * Verifies that a row whose every field is known misses none, and that a row without token usage names it.
	 */
	@Test
	public void missingFieldsAreNamed()
	{
		// Requirement: R-I217
		requireThat(row(Optional.of(new TokenUsage(1, 2, 3, 4))).missingFields(), "complete").isEmpty();
		requireThat(row(Optional.empty()).missingFields(), "withoutUsage").containsExactly(List.of("usage"));
	}

	/**
	 * Verifies that the table has a header, a separator and one line for each session.
	 */
	@Test
	public void tableHasOneLinePerSession()
	{
		// Requirement: R-I217
		AuthorSessionRow row = row(Optional.of(new TokenUsage(1, 2, 3, 4)));
		String table = SessionTable.render(List.of(row, row));
		requireThat(table.strip().lines().count(), "lines").isEqualTo(4L);
	}
}
