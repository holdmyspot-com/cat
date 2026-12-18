package com.holdmyspot.cat.common.optimizer.measurement.test;

import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reports the story format measurement from the rows that the drivers wrote.
 * <p>
 * {@code table --rows <file>} prints one table row for each session, and {@code compare --rows <file> --harness
 * <name> --correction-cap <fraction>} compares the formats over the pairs whose two sessions completed: the ratio of
 * the medians of output tokens and of seconds with their one-sided bootstrap upper bounds, which resample whole pairs,
 * the Hodges-Lehmann ratios, and the increase in correction turns with its upper bound, against the cap that the
 * user sets. Optional: {@code --resamples} (10000), {@code --confidence} (0.95), {@code --seed} (1),
 * {@code --tokens-threshold} (0.80) and {@code --seconds-threshold} (0.85). Each rows file takes its own
 * {@code --rows}, and an unknown option is refused.
 */
public final class MeasurementReport
{
	/**
	 * The options that the report takes. {@code --rows} may be given once for each file.
	 */
	private static final Set<String> OPTIONS = Set.of("--rows", "--harness", "--correction-cap", "--resamples",
		"--confidence", "--seed", "--tokens-threshold", "--seconds-threshold");
	/**
	 * Prevents instantiation.
	 */
	private MeasurementReport()
	{
	}

	/**
	 * Runs the report.
	 *
	 * @param args the command's arguments
	 */
	public static void main(String[] args)
	{
		System.exit(run(Arrays.asList(args), System.out, System.err));
	}

	/**
	 * Runs the report.
	 *
	 * @param arguments the command's arguments
	 * @param out       receives the report
	 * @param err       receives refusals
	 * @return the exit status: 0 on success, 2 for refused arguments, 1 if a file cannot be read
	 */
	public static int run(List<String> arguments, PrintStream out, PrintStream err)
	{
		if (arguments.isEmpty())
		{
			err.println("Usage: table --rows <file> [--rows <file>]... | compare --rows <file> [--rows <file>]... " +
				"--harness <name> --correction-cap <fraction>");
			return 2;
		}
		Map<String, List<String>> options = new HashMap<>();
		for (int i = 1; i < arguments.size(); i += 2)
		{
			String option = arguments.get(i);
			if (!OPTIONS.contains(option))
			{
				err.println("Unknown option: " + option + "; give each file its own --rows. Options: " + OPTIONS);
				return 2;
			}
			if (i + 1 == arguments.size())
			{
				err.println(option + " needs a value");
				return 2;
			}
			options.computeIfAbsent(option, _ -> new ArrayList<>()).add(arguments.get(i + 1));
		}
		try
		{
			List<AuthorSessionRow> rows = rows(options.getOrDefault("--rows", List.of()));
			return switch (arguments.getFirst())
			{
				case "table" ->
				{
					out.print(SessionTable.render(rows));
					yield 0;
				}
				case "compare" -> compare(rows, options, out, err);
				default ->
				{
					err.println("Unknown report: " + arguments.getFirst());
					yield 2;
				}
			};
		}
		catch (IOException e)
		{
			err.println(e.getMessage());
			return 1;
		}
		catch (IllegalArgumentException e)
		{
			err.println(e.getMessage());
			return 2;
		}
	}

	/**
	 * Reads the rows of some files.
	 *
	 * @param files the files
	 * @return the rows, in file order
	 * @throws IOException if a file cannot be read
	 */
	private static List<AuthorSessionRow> rows(List<String> files) throws IOException
	{
		if (files.isEmpty())
			throw new IllegalArgumentException("--rows names no file");
		JsonMapper json = JsonMapper.builder().build();
		List<AuthorSessionRow> rows = new ArrayList<>();
		for (String file : files)
		{
			for (String line : Files.readAllLines(Path.of(file)))
			{
				if (!line.isBlank())
					rows.add(AuthorSessionRow.read(json.readTree(line)));
			}
		}
		return rows;
	}

	/**
	 * Returns an option's single value.
	 *
	 * @param options  the options
	 * @param name     the option's name
	 * @param fallback the value if the option is absent, or {@code null} if it is required
	 * @return the value
	 */
	private static String value(Map<String, List<String>> options, String name, String fallback)
	{
		List<String> values = options.get(name);
		if (values == null)
		{
			if (fallback == null)
				throw new IllegalArgumentException("Missing option: " + name);
			return fallback;
		}
		if (values.size() > 1)
			throw new IllegalArgumentException(name + " is given twice");
		return values.getFirst();
	}

	/**
	 * Compares the formats in one harness.
	 *
	 * @param rows    the rows
	 * @param options the options
	 * @param out     receives the comparison
	 * @param err     receives refusals
	 * @return the exit status
	 */
	private static int compare(List<AuthorSessionRow> rows, Map<String, List<String>> options, PrintStream out,
		PrintStream err)
	{
		String harness = value(options, "--harness", null);
		BigDecimal cap = new BigDecimal(value(options, "--correction-cap", null));
		PairedBootstrap.Bootstrap bootstrap = new PairedBootstrap.Bootstrap(
			Integer.parseInt(value(options, "--resamples", "10000")),
			new BigDecimal(value(options, "--confidence", "0.95")), Long.parseLong(value(options, "--seed", "1")));
		BigDecimal tokensThreshold = new BigDecimal(value(options, "--tokens-threshold", "0.80"));
		BigDecimal secondsThreshold = new BigDecimal(value(options, "--seconds-threshold", "0.85"));
		Map<Integer, AuthorSessionRow[]> byPair = new TreeMap<>();
		for (AuthorSessionRow row : rows)
		{
			if (!row.context().harness().equals(harness))
				continue;
			AuthorSessionRow[] pair = byPair.computeIfAbsent(row.context().pair(), _ -> new AuthorSessionRow[2]);
			int index = row.context().arm().ordinal();
			if (pair[index] != null)
			{
				err.println("Pair " + row.context().pair() + " has two " + row.context().arm().arm() + " sessions");
				return 2;
			}
			pair[index] = row;
		}
		List<PairedBootstrap.Pair> tokens = new ArrayList<>();
		List<PairedBootstrap.Pair> nanos = new ArrayList<>();
		List<PairedBootstrap.Corrections> corrections = new ArrayList<>();
		List<String> excluded = new ArrayList<>();
		for (Map.Entry<Integer, AuthorSessionRow[]> entry : byPair.entrySet())
		{
			AuthorSessionRow activity = entry.getValue()[TrialFormat.ACTIVITY.ordinal()];
			AuthorSessionRow story = entry.getValue()[TrialFormat.STORY.ordinal()];
			String reason = exclusion(activity, story);
			if (!reason.isEmpty())
			{
				excluded.add("pair " + entry.getKey() + ": " + reason);
				continue;
			}
			int number = entry.getKey();
			tokens.add(new PairedBootstrap.Pair(number, output(activity), output(story)));
			nanos.add(new PairedBootstrap.Pair(number, activity.measure().durationNanos(),
				story.measure().durationNanos()));
			corrections.add(new PairedBootstrap.Corrections(number, activity.measure().correctionTurn(),
				story.measure().correctionTurn()));
		}
		out.println("harness: " + harness);
		out.println("pairs compared: " + tokens.size() + "; excluded: " + excluded);
		if (tokens.isEmpty())
		{
			err.println("No pair has two completed sessions");
			return 2;
		}
		boolean tokensPass = measure(out, "output tokens", tokens, bootstrap, tokensThreshold);
		boolean secondsPass = measure(out, "seconds", nanos, bootstrap, secondsThreshold);
		Fraction increase = PairedBootstrap.increase(corrections);
		Fraction increaseBound = PairedBootstrap.increaseUpperBound(corrections, bootstrap);
		long activityCorrections = corrections.stream().filter(PairedBootstrap.Corrections::activity).count();
		long storyCorrections = corrections.stream().filter(PairedBootstrap.Corrections::story).count();
		boolean correctionsPass = increaseBound.isAtMost(cap);
		out.println("correction turns: activity " + activityCorrections + " of " + corrections.size() + ", story " +
			storyCorrections + " of " + corrections.size() + "; increase " + increase + ", upper bound " +
			increaseBound + ", cap " + cap.toPlainString() + ": " + verdict(correctionsPass));
		out.println("bootstrap: " + bootstrap.resamples() + " resamples of whole pairs, rank " + bootstrap.rank() +
			" (confidence " + bootstrap.confidence().toPlainString() + "), seed " + bootstrap.seed());
		out.println("story format: " + verdict(tokensPass && secondsPass && correctionsPass));
		return 0;
	}

	/**
	 * Returns why a pair is left out of the comparison.
	 *
	 * @param activity the activity session, or {@code null} if the pair has none
	 * @param story    the story session, or {@code null} if the pair has none
	 * @return the reason, or empty if the pair is compared
	 */
	private static String exclusion(AuthorSessionRow activity, AuthorSessionRow story)
	{
		if (activity == null)
			return "no activity session";
		if (story == null)
			return "no story session";
		List<String> reasons = new ArrayList<>();
		for (AuthorSessionRow row : List.of(activity, story))
		{
			String arm = row.context().arm().arm();
			if (row.measure().outcome() == SessionOutcome.NOT_COMPLETED)
				reasons.add(arm + " did not complete");
			else if (row.measure().usage().isEmpty())
				reasons.add(arm + " reported no tokens");
		}
		return String.join(", ", reasons);
	}

	/**
	 * Returns the output tokens of a session that reported them.
	 *
	 * @param row the session
	 * @return the output tokens
	 */
	private static long output(AuthorSessionRow row)
	{
		return row.measure().usage().map(TokenUsage::output).orElseThrow();
	}

	/**
	 * Prints the comparison of one measure.
	 *
	 * @param out       receives the line
	 * @param name      the measure's name
	 * @param pairs     the pairs
	 * @param bootstrap how to resample
	 * @param threshold the most that the upper bound may be
	 * @return {@code true} if the upper bound is at most the threshold
	 */
	private static boolean measure(PrintStream out, String name, List<PairedBootstrap.Pair> pairs,
		PairedBootstrap.Bootstrap bootstrap, BigDecimal threshold)
	{
		Fraction ratio = PairedBootstrap.ratioOfMedians(pairs);
		Fraction bound = PairedBootstrap.upperBound(pairs, bootstrap);
		boolean pass = bound.isAtMost(threshold);
		out.println(name + ": ratio of medians (story / activity) " + ratio + ", upper bound " + bound +
			", threshold " + threshold.toPlainString() + ": " + verdict(pass) + "; Hodges-Lehmann ratio " +
			String.format(Locale.ROOT, "%.4f", PairedBootstrap.hodgesLehmann(pairs)));
		return pass;
	}

	/**
	 * Returns the word for a decision.
	 *
	 * @param pass the decision
	 * @return {@code passes} or {@code fails}
	 */
	private static String verdict(boolean pass)
	{
		if (pass)
			return "passes";
		return "fails";
	}
}
