package com.example.plugins;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The plugins that the application has loaded, by name.
 */
public final class PluginRegistry
{
	private static final Map<String, Plugin> PLUGINS = new HashMap<>();

	private PluginRegistry()
	{
	}

	/**
	 * Adds a plugin, replacing any plugin of the same name.
	 *
	 * @param plugin the plugin
	 */
	public static void register(Plugin plugin)
	{
		PLUGINS.put(plugin.name(), plugin);
	}

	/**
	 * Returns the names of the registered plugins.
	 *
	 * @return the names
	 */
	public static Set<String> names()
	{
		return Set.copyOf(PLUGINS.keySet());
	}

	/**
	 * Removes every plugin.
	 */
	public static void clear()
	{
		PLUGINS.clear();
	}
}
