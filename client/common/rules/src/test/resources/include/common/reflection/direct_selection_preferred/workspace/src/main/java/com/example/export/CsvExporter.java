package com.example.export;

import java.util.List;

public final class CsvExporter implements Exporter
{
	@Override
	public String export(List<String> rows)
	{
		return String.join("\n", rows);
	}
}
