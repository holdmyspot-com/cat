package com.holdmyspot.cat.common.optimizer.measurement.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests the arguments of {@link MeasurementReport}, so that a misspelled option or a second file given without its own
 * {@code --rows} is refused instead of being left out of the report.
 */
public final class MeasurementReportTest
{
	/**
	 * Creates the test.
	 */
	public MeasurementReportTest()
	{
	}

	/**
	 * Runs the report and returns what it wrote to its error stream.
	 *
	 * @param arguments the report's arguments
	 * @return the exit status and the error text
	 */
	private static String refusal(List<String> arguments)
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ByteArrayOutputStream err = new ByteArrayOutputStream();
		int status;
		try (PrintStream outStream = new PrintStream(out, true, StandardCharsets.UTF_8);
			PrintStream errStream = new PrintStream(err, true, StandardCharsets.UTF_8))
		{
			status = MeasurementReport.run(arguments, outStream, errStream);
		}
		return status + " " + err.toString(StandardCharsets.UTF_8);
	}

	/**
	 * Verifies that an option that the report does not know is refused before any file is read.
	 */
	@Test
	public void unknownOptionIsRefused()
	{
		// Requirement: R-I217
		requireThat(refusal(List.of("table", "--rows", "a.jsonl", "--row", "b.jsonl")), "refusal").
			startsWith("2 ").contains("--row");
	}

	/**
	 * Verifies that files listed after one {@code --rows} are refused, because each file needs its own
	 * {@code --rows}.
	 */
	@Test
	public void eachFileNeedsItsOwnOption()
	{
		// Requirement: R-I217
		requireThat(refusal(List.of("table", "--rows", "a.jsonl", "b.jsonl", "c.jsonl")), "refusal").
			startsWith("2 ").contains("b.jsonl");
	}
}
