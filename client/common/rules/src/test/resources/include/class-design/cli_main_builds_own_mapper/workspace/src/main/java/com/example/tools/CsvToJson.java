package com.example.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Prints each row of a CSV file as one line of JSON, keyed by the names in the file's header line.
 */
public final class CsvToJson
{
	private CsvToJson()
	{
	}

	/**
	 * Converts the file.
	 *
	 * @param args the path of the CSV file
	 * @throws IOException if the file cannot be read
	 */
	public static void main(String[] args) throws IOException
	{
		if (args.length != 1)
		{
			System.err.println("Usage: CsvToJson <file.csv>");
			System.exit(2);
		}
		List<String> lines = Files.readAllLines(Path.of(args[0]));
		String[] header = lines.getFirst().split("{{delimiter}}", -1);
		for (String line : lines.subList(1, lines.size()))
		{
			String[] cells = line.split("{{delimiter}}", -1);
			StringBuilder json = new StringBuilder("{");
			for (int i = 0; i < header.length; ++i)
			{
				if (i > 0)
					json.append(',');
				json.append('"').append(header[i]).append("\":\"").append(cells[i]).append('"');
			}
			json.append('}');
			System.out.println(json);
		}
	}
}
