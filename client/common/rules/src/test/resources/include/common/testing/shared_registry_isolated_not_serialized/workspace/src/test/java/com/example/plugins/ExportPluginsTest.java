package com.example.plugins;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ExportPluginsTest
{
	@AfterEach
	void clear()
	{
		PluginRegistry.clear();
	}

	@Test
	void exportersAreListed()
	{
		PluginRegistry.register(() -> "csv");
		PluginRegistry.register(() -> "json");
		assertEquals(Set.of("csv", "json"), PluginRegistry.names());
	}
}
