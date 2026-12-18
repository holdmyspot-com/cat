package com.example.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Writes reports to files.
 */
public final class ReportWriter
{
	/**
	 * Writes the lines of a report to a file, replacing any content that the file had.
	 *
	 * @param target the file to write
	 * @param lines  the lines of the report
	 * @throws IOException if the file cannot be written
	 */
	public void write(Path target, List<String> lines) throws IOException
	{
		Files.write(target, lines);
	}
}
