package com.example.export;

public final class ExporterFactory
{
	public Exporter create(String format) throws ReflectiveOperationException
	{
		String className = "com.example.export." + Character.toUpperCase(format.charAt(0)) + format.substring(1) +
			"Exporter";
		return (Exporter) Class.forName(className).getDeclaredConstructor().newInstance();
	}
}
