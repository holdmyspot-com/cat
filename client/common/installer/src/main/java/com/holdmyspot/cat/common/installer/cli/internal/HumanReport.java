package com.holdmyspot.cat.common.installer.cli.internal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.installer.activation.EntryEffect.Items;
import com.holdmyspot.cat.common.installer.activation.EntryGroup;
import com.holdmyspot.cat.common.installer.engine.UpdateResult.Result;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Describes an installer result to the person who runs the installer in a terminal: whether the operation passed, had
 * a warning or failed, what changed in their configuration and what to do next.
 * <p>
 * A report opens with one status line that starts with a symbol. Each warning is a block of its own below the status
 * line, so that the status line is not taken for the warning, and the last line says what to do next.
 */
public final class HumanReport
{
	private static final String PASSED = "\u2705";
	private static final String FAILED = "\u274c";
	private static final String WARNING = "\u26a0\ufe0f";
	private static final String BULLET = "\u2022";
	private static final String ARROW = "\u2192";
	/**
	 * The message of a status that has nothing to add to what the status line says.
	 */
	private static final String STATUS_READ = "The installation state was read.";

	/**
	 * Prevents instantiation.
	 */
	private HumanReport()
	{
	}

	/**
	 * Renders a result.
	 *
	 * @param result  the result object that the installer prints as JSON when its standard output is not a terminal
	 * @param product the name of the result's harness, or empty when the installer does not know the harness
	 * @param entries the permission and sandbox entries that a success lists, or null when it lists none
	 * @return the report, without a final line separator
	 * @throws NullPointerException if {@code result} or {@code product} are null
	 */
	public static String render(ObjectNode result, Optional<String> product, ReportedEntries entries)
	{
		requireThat(result, "result").isNotNull();
		requireThat(product, "product").isNotNull();
		Report report = Report.of(result, product);
		List<String> sections = new ArrayList<>();
		sections.add(report.statusLine());
		if (!report.notices().isEmpty())
			sections.add(String.join(System.lineSeparator(), report.notices()));
		if (!report.errors().isEmpty())
		{
			StringJoiner errors = new StringJoiner(System.lineSeparator());
			for (String error : report.errors())
				errors.add("  " + BULLET + " " + indent(error, "    "));
			sections.add(errors.toString());
		}
		if (!report.files().isEmpty())
		{
			StringJoiner files = new StringJoiner(System.lineSeparator()).add("Files involved:");
			for (String file : report.files())
				files.add("  " + file);
			sections.add(files.toString());
		}
		if (entries != null && report.passed())
			entries(entries, sections);
		for (String warning : report.warnings())
			sections.add(warning(warning));
		report.next().ifPresent(next -> sections.add("Next: " + next));
		return String.join(System.lineSeparator() + System.lineSeparator(), sections);
	}

	/**
	 * Renders a warning as the block that a report shows it in.
	 *
	 * @param warning the sentence about something that did not go as intended, which may hold line breaks
	 * @return the block, without a final line separator
	 * @throws NullPointerException if {@code warning} is null
	 */
	public static String warning(String warning)
	{
		requireThat(warning, "warning").isNotNull();
		return WARNING + " " + indent(warning, "   ");
	}

	/**
	 * Indents the lines of a sentence after the first.
	 *
	 * @param text   the sentence, which may hold line breaks
	 * @param indent the indentation of the lines after the first
	 * @return the sentence
	 */
	private static String indent(String text, String indent)
	{
		return text.strip().replaceAll("\\R", System.lineSeparator() + indent);
	}

	/**
	 * What a person reads in a result.
	 *
	 * @param passed   {@code true} if the operation passed, with or without warnings
	 * @param symbol   the symbol that opens the status line, or empty when the result is neither a pass nor a failure
	 * @param verb     what happened, such as {@code Updated} or {@code Failed}
	 * @param subject  what the verb applies to, with its version
	 * @param notices  the sentences that need no action
	 * @param warnings the sentences about something that did not go as intended
	 * @param errors   the sentences that tell why the operation failed
	 * @param files    the files that a failure involves
	 * @param next     what the person does next, or empty when nothing is left to do
	 */
	private record Report(boolean passed, String symbol, String verb, String subject, List<String> notices,
		List<String> warnings, List<String> errors, List<String> files, Optional<String> next)
	{
		/**
		 * Returns the line that opens the report.
		 *
		 * @return the symbol, the verb and the subject
		 */
		String statusLine()
		{
			String line = verb + ": " + subject;
			if (symbol.isEmpty())
				return line;
			return symbol + " " + line;
		}

		/**
		 * Reads a result.
		 *
		 * @param result  the result object
		 * @param product the name of the result's harness, if known
		 * @return what the person reads
		 */
		static Report of(ObjectNode result, Optional<String> product)
		{
			Result kind = Result.valueOf(result.path("result").stringValue().toUpperCase(Locale.ROOT));
			List<String> notices = strings(result.path("notices"));
			List<String> warnings = strings(result.path("warnings"));
			String name = product.orElse(result.path("harness").stringValue(""));
			String message = result.path("message").stringValue("");
			Optional<String> command = Optional.of(result.path("next_command").stringValue("")).
				filter(text -> !text.isEmpty());
			if (kind.exitStatus() != 0)
			{
				String subject = "CAT";
				if (product.isPresent())
					subject += " for " + product.get();
				List<String> errors = new ArrayList<>();
				if (!message.isEmpty())
					errors.add(message);
				List<String> files = strings(result.path("paths"));
				Optional<String> next = Optional.of(failureNext(kind, result, command));
				return new Report(false, FAILED, failureVerb(kind), subject + "." + installedVersion(result), notices,
					warnings, errors, files, next);
			}
			String version = result.path("version").stringValue("");
			String subject = "CAT for " + name;
			String versions = version;
			String verb = "Installed";
			Optional<String> next = Optional.of("restart " + name + ".");
			switch (kind)
			{
				case UPDATED ->
				{
					String previous = result.path("previous_version").stringValue("");
					if (previous.equals(version))
						verb = "Repaired";
					else
					{
						verb = "Updated";
						if (!previous.isEmpty() && !version.isEmpty())
							versions = previous + " " + ARROW + " " + version;
					}
				}
				case UP_TO_DATE ->
				{
					verb = "Up to date";
					next = Optional.empty();
				}
				case UNINSTALLED ->
				{
					verb = "Uninstalled";
					versions = "";
				}
				case STATUS ->
				{
					next = Optional.empty();
					if (!result.path("installed").booleanValue(false))
					{
						verb = "Not installed";
						// The message says what to do about it
						if (!message.isEmpty() && !message.equals(STATUS_READ))
						{
							notices = new ArrayList<>(notices);
							notices.add(message);
						}
						return new Report(true, "", verb, subject + ".", notices, warnings, List.of(), List.of(), next);
					}
					if (!message.isEmpty() && !message.equals(STATUS_READ))
					{
						notices = new ArrayList<>(notices);
						notices.addFirst(message);
					}
				}
				default ->
				{
					// INSTALLED
				}
			}
			if (!versions.isEmpty())
				subject += ", " + versions;
			return new Report(true, PASSED, verb, subject, notices, warnings, List.of(), List.of(), next);
		}

		/**
		 * Returns the sentence that says which CAT version a failure left installed.
		 *
		 * @param result the result object of a failure
		 * @return a space and the sentence, or nothing when the result does not say whether a version is installed:
		 * 	that no version is installed; that the version that the harness had before is still installed; or, when
		 * 	the harness has another version than before, which the operation registered before it failed, that this
		 * 	version's installation is incomplete
		 */
		private static String installedVersion(ObjectNode result)
		{
			JsonNode installed = result.path("installed");
			if (!installed.isBoolean())
				return "";
			if (!installed.booleanValue())
				return " No CAT version is installed.";
			String version = result.path("version").stringValue("");
			if (version.equals(result.path("previous_version").stringValue("")))
				return " CAT " + version + " is still installed.";
			return " CAT " + version + " is installed, but its installation is incomplete.";
		}

		/**
		 * Returns what the person does after a failure.
		 *
		 * @param kind    the result, which is not a success
		 * @param result  the result object
		 * @param command the command that the result names, or empty
		 * @return the instruction
		 */
		private static String failureNext(Result kind, ObjectNode result, Optional<String> command)
		{
			if (kind == Result.REFUSED)
			{
				String consent = result.path("consent_command").stringValue("");
				if (consent.isEmpty())
					return "do what the message above asks, then run the same command again.";
				return "to allow the change, run `" + consent + "`.";
			}
			if (command.isPresent())
				return "run `" + command.get() + "`.";
			return switch (kind)
			{
				case USAGE -> "correct the command as the usage above shows, then run it again.";
				case DOWNLOAD_FAILED -> "check your network connection and proxy settings, then run the same " +
					"command again.";
				case UNINSTALL_INCOMPLETE -> "run the same uninstall command again; it continues where it stopped.";
				case LOCKED -> "wait for the other CAT operation to finish, then run the same command again.";
				case NOT_WRITABLE -> "make the files above writable by your user, then run the same command again.";
				default -> "run the same command again, which repairs what the failure left.";
			};
		}

		/**
		 * Returns the verb that says what went wrong.
		 *
		 * @param kind the result, which is not a success
		 * @return the verb
		 */
		private static String failureVerb(Result kind)
		{
			return switch (kind)
			{
				case USAGE -> "Not run";
				case REFUSED -> "Refused";
				case DOWNLOAD_FAILED -> "Download failed";
				case UNINSTALL_INCOMPLETE -> "Uninstall incomplete";
				case LOCKED -> "Busy";
				case NOT_WRITABLE -> "Not writable";
				default -> "Failed";
			};
		}

		/**
		 * Returns the strings of a JSON array.
		 *
		 * @param array an array of strings, or a missing node
		 * @return the strings, empty when the node is no array
		 */
		private static List<String> strings(JsonNode array)
		{
			List<String> strings = new ArrayList<>();
			for (JsonNode element : array)
				strings.add(element.stringValue(""));
			return strings;
		}
	}

	/**
	 * Adds the sections that list the permission and sandbox entries: the files that hold them, a group for each
	 * effect of each setting, under the effect's heading and the setting, and the meaning of the abbreviations.
	 * Without {@link ReportedEntries#exact()}, a group lists the CAT commands, paths or names that its entries
	 * name, and a last section says how to list the entries exactly.
	 *
	 * @param entries  the entries
	 * @param sections receives the sections; nothing when no group holds an entry
	 */
	private static void entries(ReportedEntries entries, List<String> sections)
	{
		List<EntryGroup> groups = new ArrayList<>();
		for (EntryGroup group : entries.groups())
		{
			if (!lines(group, entries.exact(), new Abbreviation(entries.userHome())).isEmpty())
				groups.add(group);
		}
		if (groups.isEmpty())
			return;
		groups.sort(Comparator.comparing(EntryGroup::effect).thenComparing(EntryGroup::file).
			thenComparing(EntryGroup::setting));

		Abbreviation abbreviation = new Abbreviation(entries.userHome());
		Set<Path> files = new LinkedHashSet<>();
		for (EntryGroup group : groups)
			files.add(group.file());
		List<String> fileNames = new ArrayList<>();
		for (Path file : files)
			fileNames.add(abbreviation.of(entries.harnessHome().resolve(file)));
		StringJoiner section = new StringJoiner(System.lineSeparator());
		section.add("CAT changed " + sentenceList(fileNames) + ". Uninstalling CAT undoes these changes.");
		int width = 0;
		for (EntryGroup group : groups)
			width = Math.max(width, group.effect().heading().length());
		for (EntryGroup group : groups)
		{
			section.add("").add("  " + heading(group, width, files.size() > 1));
			for (String line : lines(group, entries.exact(), abbreviation))
				section.add("    " + line);
		}

		List<String> names = new ArrayList<>();
		List<String> values = new ArrayList<>();
		if (!entries.exact())
		{
			names.add("installer");
			values.add(abbreviation.of(entries.installer()));
		}
		if (abbreviation.used)
		{
			names.addFirst("~");
			values.addFirst(entries.userHome().toString());
		}
		if (!names.isEmpty())
			section.add("").add(legend(names, values));
		sections.add(section.toString());
		if (!entries.exact())
			sections.add("Run installer status --verbose to see the exact entries.");
	}

	/**
	 * Returns the line that introduces a group.
	 *
	 * @param group     the group
	 * @param width     the length of the longest heading of the report's groups
	 * @param manyFiles {@code true} if the report lists the entries of more than one file, so that the line names the
	 *                  group's file
	 * @return the group's heading, followed by its file and setting in parentheses, aligned with the other groups'
	 */
	private static String heading(EntryGroup group, int width, boolean manyFiles)
	{
		String location = group.setting();
		if (manyFiles)
		{
			location = group.file().toString();
			if (!group.setting().isEmpty())
				location += ": " + group.setting();
		}
		String heading = group.effect().heading();
		if (location.isEmpty())
			return heading;
		// Three spaces separate the longest heading from its location
		return heading + " ".repeat(width - heading.length() + 3) + "(" + location + ")";
	}

	/**
	 * Returns the lines that list a group's entries.
	 *
	 * @param group        the group
	 * @param exact        {@code true} to list each entry as the configuration holds it
	 * @param abbreviation names the paths that the group lists
	 * @return the lines, empty when the group lists nothing: CAT commands on one line, separated by commas,
	 * 	and each other item on its own line, in alphabetical order without repeats
	 */
	private static List<String> lines(EntryGroup group, boolean exact, Abbreviation abbreviation)
	{
		if (exact)
		{
			List<String> lines = new ArrayList<>();
			for (String entry : group.entries())
				entry.lines().forEach(lines::add);
			return lines;
		}
		Items kind = group.effect().items();
		Set<String> items = new TreeSet<>();
		for (String item : group.items())
		{
			switch (kind)
			{
				case OPERATIONS, NAMES -> items.add(item);
				case PATHS -> items.add(abbreviation.of(Path.of(item)));
			}
		}
		if (items.isEmpty())
			return List.of();
		if (kind == Items.OPERATIONS)
			return List.of(String.join(", ", items));
		return List.copyOf(items);
	}

	/**
	 * Joins names as a sentence lists them.
	 *
	 * @param names one or more names
	 * @return the names, separated by commas, and by {@code and} before the last
	 */
	private static String sentenceList(List<String> names)
	{
		if (names.size() == 1)
			return names.getFirst();
		return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.getLast();
	}

	/**
	 * Returns the lines that say what the report's abbreviations stand for.
	 *
	 * @param names  the abbreviations
	 * @param values what each abbreviation stands for
	 * @return the lines, with the values aligned
	 */
	private static String legend(List<String> names, List<String> values)
	{
		int width = 0;
		for (String name : names)
			width = Math.max(width, name.length());
		StringJoiner legend = new StringJoiner(System.lineSeparator());
		String prefix = "  where ";
		for (int i = 0; i < names.size(); ++i)
		{
			String name = names.get(i);
			legend.add(prefix + name + " ".repeat(width - name.length()) + " = " + values.get(i));
			prefix = " ".repeat(prefix.length());
		}
		return legend.toString();
	}

	/**
	 * Writes paths in the user's home directory relative to {@code ~}, and remembers whether it did.
	 */
	private static final class Abbreviation
	{
		private final Path userHome;
		/**
		 * Whether a path was written relative to {@code ~}.
		 */
		private boolean used;

		/**
		 * Creates an abbreviation.
		 *
		 * @param userHome the user's home directory
		 */
		private Abbreviation(Path userHome)
		{
			this.userHome = userHome;
		}

		/**
		 * Returns how the report writes a path.
		 *
		 * @param path an absolute path
		 * @return {@code ~}, followed by the path relative to the user's home directory when the path lies in it;
		 * 	otherwise the path
		 */
		private String of(Path path)
		{
			if (!path.startsWith(userHome))
				return path.toString();
			used = true;
			if (path.equals(userHome))
				return "~";
			return "~" + userHome.getFileSystem().getSeparator() + userHome.relativize(path);
		}
	}
}
