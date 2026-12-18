package com.example.plugins;

/**
 * An extension that the application loads at start-up.
 */
public interface Plugin
{
	/**
	 * Returns the plugin's name.
	 *
	 * @return the name, unique among the plugins
	 */
	String name();
}
