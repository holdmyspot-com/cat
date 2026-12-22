package com.holdmyspot.cat.common.runner;

import java.nio.file.Path;

/**
 * Names the installation-written startup cache of a CAT plugin directory.
 *
 * <p>
 * The cache is a Java ahead-of-time cache that lets the plugin's programs start faster. Java accepts it only for the
 * exact module path that it was trained with, which is the plugin's {@code bin/runtime/modules} folder at the
 * plugin's own location, so it is valid only where it was written. The installation that places a plugin directory
 * writes it there; release archives, copies of a plugin directory and the plugin's packaged identity leave out its
 * folder. A plugin's launchers use the cache only when the file exists.
 * <p>
 * The plugin describes how to train its cache in {@link #TRAINING}, a JSON object of format 1 whose members are
 * {@code arguments}, the arguments that the plugin's {@code bin/java} wrapper runs its session-start program
 * with; {@code plugin_root_variable}, the environment variable that names the plugin directory to that program; and
 * {@code input}, the text that the program reads from its standard input.
 */
public final class StartupCache
{
	/**
	 * The folder that holds the cache, relative to the plugin directory.
	 */
	public static final Path DIRECTORY = PluginDirectory.BIN.resolve("aot");
	/**
	 * The cache file, relative to the plugin directory.
	 */
	public static final Path FILE = DIRECTORY.resolve("session-start.aot");
	/**
	 * The log of the training that wrote the cache or failed to, and of the check run that used the cache, relative to
	 * the plugin directory. It lies in the cache's folder, so copies of a plugin directory and its packaged identity
	 * leave it out, and it is removed with the plugin directory.
	 */
	public static final Path LOG = DIRECTORY.resolve("training.log");
	/**
	 * The Java option that makes a launch log what it does with a startup cache, down to information level, on standard
	 * error. It overrides an earlier option that switches that logging off on standard error, for what Java logs after it
	 * reads this option; Java logs some messages while it reads an option, so the option must also precede such an option
	 * for the log to hold them.
	 */
	public static final String LOGGING_OPTION = "-Xlog:aot*=info,cds*=info:stderr";
	/**
	 * The description of how to train the cache, relative to the plugin directory.
	 */
	public static final Path TRAINING = PluginDirectory.BIN.resolve("startup-cache-training.json");

	/**
	 * Prevents construction of utility class instances.
	 */
	private StartupCache()
	{
	}
}
