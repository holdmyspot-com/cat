package com.holdmyspot.cat.common.installer.engine;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.StartupCache;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Collects what one training of a startup cache says is wrong with the cache, from the output of its launches.
 * <p>
 * A launch that runs with {@link StartupCache#LOGGING_OPTION} logs what Java does with the cache. A line of that log
 * is reported when it is a warning or an error, or when it says that the cache or a part of it was left out, rejected,
 * disabled or not used, which Java often says only at information level. A healthy training writes some lines of that
 * second sort too; {@link Launch} names them for each launch, and they are not reported there. A warning that Java
 * prints outside its log is reported when it names the cache. The rest of a launch's output, which is the program's
 * own, is not reported.
 */
public final class StartupCacheReport
{
	/**
	 * The most characters of one line of output that are read; a longer line is cut off.
	 */
	private static final int MAXIMUM_LINE_LENGTH = 500;
	/**
	 * The most different lines that a warning names.
	 */
	private static final int MAXIMUM_LINES = 20;
	/**
	 * A line of Java's log: the time since Java started, the level, the tags and the message.
	 */
	private static final Pattern LOG_LINE =
		Pattern.compile("\\[[0-9]+[.,][0-9]+s\\]\\[(\\w+) *\\]\\[([\\w,]+) *\\] ?(.*)$");
	/**
	 * A warning about the cache that Java prints outside its log.
	 */
	private static final Pattern PRINTED_WARNING = Pattern.compile(" VM warning: .*(AOT|CDS|[Ss]hared|[Aa]rchive)");
	/**
	 * The words with which a message says that something was left out, rejected, disabled or not used. A word that is
	 * part of a longer name, such as that of a class or a method, does not count.
	 */
	private static final Pattern UNUSED = Pattern.compile("(?i)(?<![\\w$./])(not used|disabled|disabling|rejected|" +
		"rejecting|skipping|skipped|excluding|excluded|left out|ignored|ignoring|unable|cannot|can't|could not|failed|" +
		"failure|incompatible|mismatch|mismatched|does not match|invalid|unsupported|not supported|not archived|" +
		"not loaded|not mapped|not available|not enabled|not allowed|not found|discarded|dropped|omitted|removed)" +
		"(?![\\w$(/]|\\.\\w)");
	/**
	 * How the message starts that says that the cache's linked classes are not used. It is wrong only in a check run:
	 * the launch that writes the cache reads a record, which has no linked classes.
	 */
	private static final String LINKED_CLASSES_UNUSED = "Using AOT-linked classes: false";
	/**
	 * How the message starts that says that Java opened the cache that it was given.
	 */
	private static final String CACHE_OPENED = "Opened AOT cache ";

	private final Set<String> lines = new LinkedHashSet<>();
	private final List<String> failures = new ArrayList<>();
	private boolean moreLines;
	private boolean checked;
	private boolean opened;
	private boolean logMissing;

	/**
	 * Creates the report of one training.
	 */
	public StartupCacheReport()
	{
	}

	/**
	 * Adds the output of one launch.
	 *
	 * @param launch the launch
	 * @param output the launch's standard output and standard error, which the caller closes
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the output cannot be read
	 */
	public void addOutput(Launch launch, Reader output) throws IOException
	{
		requireThat(launch, "launch").isNotNull();
		requireThat(output, "output").isNotNull();
		if (launch == Launch.CHECK)
			checked = true;
		Reader buffered = new BufferedReader(output);
		StringBuilder line = new StringBuilder(MAXIMUM_LINE_LENGTH);
		for (int next = buffered.read(); next != -1; next = buffered.read())
		{
			if (next == '\n')
			{
				addLine(launch, line.toString().stripTrailing());
				line.setLength(0);
			}
			else if (line.length() < MAXIMUM_LINE_LENGTH)
				line.append((char) next);
		}
		addLine(launch, line.toString().stripTrailing());
	}

	/**
	 * Adds a failure of the training or of its check run.
	 *
	 * @param failure the sentence that reports it
	 * @throws NullPointerException     if {@code failure} is null
	 * @throws IllegalArgumentException if {@code failure} is blank
	 */
	public void addFailure(String failure)
	{
		requireThat(failure, "failure").isNotBlank();
		failures.add(failure);
	}

	/**
	 * Adds the failure that left the training without its log. The warning then does not send the user to the log.
	 *
	 * @param failure the sentence that reports it
	 * @throws NullPointerException     if {@code failure} is null
	 * @throws IllegalArgumentException if {@code failure} is blank
	 */
	void addMissingLog(String failure)
	{
		addFailure(failure);
		logMissing = true;
	}

	/**
	 * Returns the warning that tells the user what is wrong with the cache.
	 *
	 * @param log the file that holds the launches' output
	 * @return the failures, the reported lines and the log, or empty when nothing was added that is wrong; output of a
	 *         check run that never says that Java opened the cache is wrong, because the cache is then unchecked
	 * @throws NullPointerException if {@code log} is null
	 */
	public Optional<String> warning(Path log)
	{
		requireThat(log, "log").isNotNull();
		Optional<String> warning = warningWithoutLog();
		if (logMissing)
			return warning;
		return warning.map(text -> text + " The log of the training is " + log + ".");
	}

	/**
	 * Returns the warning of {@link #warning(Path)} without the sentence that names the log, for a log that is gone.
	 *
	 * @return the warning, or empty when nothing was added that is wrong
	 */
	Optional<String> warningWithoutLog()
	{
		boolean unchecked = checked && !opened;
		if (lines.isEmpty() && failures.isEmpty() && !unchecked)
			return Optional.empty();
		StringBuilder warning = new StringBuilder(1024).
			append("CAT's startup cache may not work, so CAT's programs may start slower.");
		for (String failure : failures)
			warning.append(' ').append(failure);
		if (unchecked)
			warning.append(" Java did not say that it opened the cache, so the cache is unchecked.");
		if (!lines.isEmpty())
		{
			warning.append(" Java reported: ").append(String.join("; ", lines));
			if (moreLines)
				warning.append("; and more such lines");
			warning.append('.');
		}
		return Optional.of(warning.toString());
	}

	/**
	 * Records what one line of a launch's output says.
	 *
	 * @param launch the launch
	 * @param line   the line, without its line ending
	 */
	private void addLine(Launch launch, String line)
	{
		Matcher logged = LOG_LINE.matcher(line);
		if (!logged.find())
		{
			if (PRINTED_WARNING.matcher(line).find())
				report(line);
			return;
		}
		List<String> tags = List.of(logged.group(2).split(","));
		if (!tags.contains("aot") && !tags.contains("cds"))
			return;
		String level = logged.group(1);
		String message = logged.group(3).strip();
		if (launch == Launch.CHECK && message.startsWith(CACHE_OPENED))
			opened = true;
		boolean severe = level.equals("warning") || level.equals("error");
		boolean unusedLinkedClasses = launch == Launch.CHECK && message.startsWith(LINKED_CLASSES_UNUSED);
		boolean saysUnused = UNUSED.matcher(message).find() && !launch.isHealthy(message);
		if (severe || unusedLinkedClasses || saysUnused)
		{
			// A message that ends its own sentence would put a period before the separator that follows it
			if (message.endsWith("."))
				message = message.substring(0, message.length() - 1);
			report("[" + level + "][" + logged.group(2) + "] " + message);
		}
	}

	/**
	 * Keeps a line for the warning, once, up to the most lines that a warning names.
	 *
	 * @param line the line
	 */
	private void report(String line)
	{
		if (lines.contains(line))
			return;
		if (lines.size() == MAXIMUM_LINES)
			moreLines = true;
		else
			lines.add(line);
	}

	/**
	 * A launch of a training, with the messages that a healthy one writes although they read as if something were left
	 * out or disabled.
	 */
	public enum Launch
	{
		/**
		 * The launch that records what the program loads. Java keeps no class that it generates while the program runs
		 * or that only writes a cache, and a record holds no module graph.
		 */
		RECORD("Skipping \\S+: used only when dumping CDS archive|Skipping \\S+: dynamically generated|" +
			"regenerate_class excluding klass java/lang/invoke/.*|Full module graph = disabled"),
		/**
		 * The launch that writes the cache from the record. It reports the module graph that the record lacks before it
		 * builds one, and runs none of the program's threads.
		 */
		CREATE("Disabled all JVMTI agents during -XX:AOTMode=create|(initial )?full module graph: disabled|" +
			"JVM_StartThread\\(\\) ignored: .*"),
		/**
		 * The run of the program that uses the finished cache, which should leave nothing out.
		 */
		CHECK("(?!)");

		private final Pattern healthy;

		/**
		 * Creates a launch.
		 *
		 * @param healthy matches the whole of each message that a healthy launch writes
		 */
		Launch(String healthy)
		{
			this.healthy = Pattern.compile(healthy);
		}

		/**
		 * Indicates whether a healthy launch writes a message.
		 *
		 * @param message the message
		 * @return {@code true} if a healthy launch writes it
		 */
		private boolean isHealthy(String message)
		{
			return healthy.matcher(message).matches();
		}
	}
}
