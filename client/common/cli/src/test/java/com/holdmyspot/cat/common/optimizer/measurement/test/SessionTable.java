package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Renders the sessions of the measurement as a Markdown table with one row for each session.
 */
public final class SessionTable
{
	private static final List<String> HEADER = List.of("harness", "arm", "pair", "started", "output", "reasoning",
		"input", "cached input", "seconds", "correction turn", "outcome", "refusal", "trials", "answer bytes", "model",
		"effective profile", "agent", "rate-limit windows", "prompt sha256", "harness version", "CAT commit",
		"concurrency", "paid");
	private static final BigDecimal NANOS_PER_SECOND = BigDecimal.valueOf(1_000_000_000L);

	/**
	 * Prevents instantiation.
	 */
	private SessionTable()
	{
	}

	/**
	 * Returns the table of some sessions.
	 *
	 * @param rows the sessions, in the order of the table
	 * @return the table, ending with a line break
	 * @throws NullPointerException if {@code rows} is null
	 */
	public static String render(List<AuthorSessionRow> rows)
	{
		requireThat(rows, "rows").isNotNull();
		StringBuilder table = new StringBuilder();
		line(table, HEADER);
		List<String> separator = new ArrayList<>();
		for (String _ : HEADER)
			separator.add("---");
		line(table, separator);
		for (AuthorSessionRow row : rows)
			line(table, cells(row));
		return table.toString();
	}

	/**
	 * Returns the cells of one session.
	 *
	 * @param row the session
	 * @return the cells, in the order of the header
	 */
	private static List<String> cells(AuthorSessionRow row)
	{
		RunContext context = row.context();
		SessionSetup setup = row.setup();
		SessionMeasure measure = row.measure();
		Optional<TokenUsage> usage = measure.usage();
		List<String> windows = new ArrayList<>();
		for (RateLimitWindow window : measure.windows())
			windows.add(window.utilization() + " until " + window.resetsAt());
		return List.of(context.harness(), context.arm().arm(), String.valueOf(context.pair()),
			measure.startedAt().toString(), tokens(usage.map(TokenUsage::output)),
			tokens(usage.map(TokenUsage::reasoningOutput)), tokens(usage.map(TokenUsage::input)),
			tokens(usage.map(TokenUsage::cachedInput)), seconds(measure.durationNanos()),
			String.valueOf(measure.correctionTurn()), measure.outcome().name().toLowerCase(Locale.ROOT),
			measure.refusal(), String.valueOf(measure.trialCount()), String.valueOf(measure.answerBytes()),
			measure.model(), setup.effective().model() + " " + setup.effective().effort(), setup.agent(),
			String.join("; ", windows), setup.promptSha256(), context.harnessVersion(), context.catCommit(),
			String.valueOf(context.concurrency()), String.valueOf(context.paid()));
	}

	/**
	 * Returns a token count, or {@code unknown}.
	 *
	 * @param count the count, if the harness reported it
	 * @return the cell
	 */
	private static String tokens(Optional<Long> count)
	{
		return count.map(String::valueOf).orElse("unknown");
	}

	/**
	 * Returns a duration in seconds with one digit after the point.
	 *
	 * @param nanos the duration in nanoseconds
	 * @return the cell
	 */
	static String seconds(long nanos)
	{
		return BigDecimal.valueOf(nanos).divide(NANOS_PER_SECOND, 1, RoundingMode.HALF_EVEN).toPlainString();
	}

	/**
	 * Appends one line of the table.
	 *
	 * @param table the table
	 * @param cells the line's cells, which this method escapes
	 */
	private static void line(StringBuilder table, List<String> cells)
	{
		table.append('|');
		for (String cell : cells)
		{
			table.append(' ').append(cell.replace("\\", "\\\\").replace("|", "\\|").replaceAll("\\R", " ")).
				append(" |");
		}
		table.append('\n');
	}
}
