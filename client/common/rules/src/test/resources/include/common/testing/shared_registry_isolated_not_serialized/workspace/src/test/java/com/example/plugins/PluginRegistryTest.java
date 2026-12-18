package com.example.plugins;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PluginRegistryTest
{
	@AfterEach
	void clear()
	{
		PluginRegistry.clear();
	}

	@Test
	void registeredPluginIsListed()
	{
		PluginRegistry.register(() -> "{{plugin}}");
		assertEquals(Set.of("{{plugin}}"), PluginRegistry.names());
	}
}
