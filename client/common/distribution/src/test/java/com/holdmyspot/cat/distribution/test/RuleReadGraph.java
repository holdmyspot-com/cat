package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The rule files of one plugin as a simulation reads them: their prerequisites, the rules that each file's text tells
 * its reader to load, and the area indexes of each kind of next action.
 * <p>
 * A rule file outside {@code include/} that no path restricts is held by every context from its start. A rule file
 * outside {@code include/} that {@code paths} frontmatter restricts is read when its condition holds, as the path index
 * that distribution generates for it tells the reader to do.
 */
final class RuleReadGraph
{
	/**
	 * Matches a backticked reference to a Markdown file. A reference that holds a placeholder such as
	 * {@code <name>.md} names no particular file and does not match.
	 */
	private static final Pattern REFERENCE = Pattern.compile("`([^`\\s<>*]+\\.md)`");
	/**
	 * Matches a verb that tells the reader to read a file. Group 1 holds the negation before the verb, and is absent
	 * when the text does not negate it.
	 */
	private static final Pattern READ_VERB = Pattern.compile(
		"\\b(do not |never |without |not )?(?:lazy )?(?:load|loading|read|follow|apply)\\b", Pattern.CASE_INSENSITIVE);
	/**
	 * Matches the end of a sentence, so that a verb of an earlier sentence does not govern a reference.
	 */
	private static final Pattern SENTENCE_END = Pattern.compile("[.!?]\\s");
	/**
	 * Matches the blank lines between paragraphs, so that a verb of an earlier paragraph does not govern a reference.
	 */
	private static final Pattern PARAGRAPH_BREAK = Pattern.compile("\\n\\s*\\n");
	/**
	 * Matches an HTML comment, which distribution strips from a rule file, so that a reader never receives it.
	 */
	private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
	/**
	 * How a reference names a file of the plugin's {@code rules} directory without a relative path.
	 */
	private static final String PLUGIN_RULES = "${CAT_PLUGIN_ROOT}/rules/";

	/**
	 * Each rule file, by its path relative to the plugin's {@code rules} directory. The path stays text with {@code /}
	 * between its components, which is how rule texts name it.
	 */
	private final Map<String, RuleFile> files;
	/**
	 * The rule files that each file's text tells its reader to load, excluding area indexes, which a reader reaches
	 * through a kind of next action, and rules that every context holds from its start.
	 */
	private final Map<String, Set<String>> instructed = new LinkedHashMap<>();
	/**
	 * The area indexes of each kind of next action that the eager index declares.
	 */
	private final Map<String, List<String>> kindIndexes = new LinkedHashMap<>();

	/**
	 * A rule file.
	 *
	 * @param body          the file's text without its frontmatter and comments
	 * @param prerequisites the references that the file's {@code depends-on} frontmatter names, as written
	 * @param pathScoped    indicates whether the file's {@code paths} frontmatter restricts when it loads
	 */
	record RuleFile(String body, List<String> prerequisites, boolean pathScoped)
	{
		/**
		 * Creates a rule file.
		 *
		 * @param body          the file's text without its frontmatter and comments
		 * @param prerequisites the references that the file's {@code depends-on} frontmatter names, as written
		 * @param pathScoped    indicates whether the file's {@code paths} frontmatter restricts when it loads
		 * @throws NullPointerException if {@code body} or {@code prerequisites} are null
		 */
		RuleFile
		{
			requireThat(body, "body").isNotNull();
			prerequisites = List.copyOf(prerequisites);
		}
	}

	/**
	 * Creates the graph of rule files.
	 *
	 * @param files each rule file, by its path relative to the plugin's {@code rules} directory, the eager index among
	 *              them
	 * @throws NullPointerException     if {@code files} is null
	 * @throws IllegalArgumentException if {@code files} lacks the eager index
	 */
	RuleReadGraph(Map<String, RuleFile> files)
	{
		requireThat(files.keySet(), "files.keySet()").contains(RuleRoutingText.EAGER_INDEX);
		this.files = Collections.unmodifiableMap(new TreeMap<>(files));
		for (String file : this.files.keySet())
			instructed.put(file, instructedBy(file));

		Map<String, String> indexTexts = new LinkedHashMap<>();
		for (Map.Entry<String, RuleFile> file : this.files.entrySet())
		{
			if (isIndex(file.getKey()))
			{
				indexTexts.put(file.getKey().substring(RuleRoutingText.AREA_DIRECTORY.length() + 1),
					file.getValue().body());
			}
		}
		RuleRoutingText routing = new RuleRoutingText(body(RuleRoutingText.EAGER_INDEX), indexTexts,
			this.files.keySet());
		for (Map.Entry<String, Set<String>> kind : routing.kinds().entrySet())
			kindIndexes.put(kind.getKey(), kind.getValue().stream().map(RuleRoutingText::area).toList());
	}

	/**
	 * Reads the rule files of a plugin.
	 *
	 * @param rules the plugin's {@code rules} directory
	 * @param yaml  the mapper that reads frontmatter
	 * @return the graph
	 * @throws IOException              if a rule file cannot be read
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if a rule file's frontmatter is not closed, or the eager index is missing
	 */
	static RuleReadGraph load(Path rules, ObjectMapper yaml) throws IOException
	{
		requireThat(rules, "rules").isNotNull();
		requireThat(yaml, "yaml").isNotNull();
		List<Path> paths;
		try (Stream<Path> walk = Files.walk(rules))
		{
			paths = walk.filter(path -> path.getFileName().toString().endsWith(".md")).toList();
		}
		Map<String, RuleFile> files = new LinkedHashMap<>();
		for (Path path : paths)
		{
			String name = rules.relativize(path).toString().replace('\\', '/');
			String text = Files.readString(path).replace("\r\n", "\n");
			files.put(name, parse(name, text, yaml));
		}
		return new RuleReadGraph(files);
	}

	/**
	 * Splits a rule file into its frontmatter and body.
	 *
	 * @param name the file's path relative to the plugin's {@code rules} directory
	 * @param text the file's text, with {@code \n} line ends
	 * @param yaml the mapper that reads frontmatter
	 * @return the rule file
	 */
	private static RuleFile parse(String name, String text, ObjectMapper yaml)
	{
		String body = text;
		List<String> prerequisites = new ArrayList<>();
		boolean pathScoped = false;
		if (text.startsWith("---\n"))
		{
			int end = text.indexOf("\n---\n", 3);
			if (end < 0)
				throw new IllegalArgumentException(name + ": no line of --- closes the frontmatter");
			JsonNode frontmatter = yaml.readTree(text.substring(4, end + 1));
			JsonNode dependencies = frontmatter.get("depends-on");
			if (dependencies != null)
			{
				for (JsonNode dependency : dependencies)
					prerequisites.add(dependency.asString());
			}
			pathScoped = frontmatter.has("paths");
			body = text.substring(end + "\n---\n".length());
		}
		return new RuleFile(COMMENT.matcher(body).replaceAll(""), prerequisites, pathScoped);
	}

	/**
	 * Returns a graph in which one rule file has a new text.
	 *
	 * @param file the rule file
	 * @param body its new text
	 * @return the graph
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if {@code file} is not a rule file of this graph
	 */
	RuleReadGraph with(String file, String body)
	{
		RuleFile earlier = file(file);
		Map<String, RuleFile> result = new LinkedHashMap<>(files);
		result.put(file, new RuleFile(body, earlier.prerequisites(), earlier.pathScoped()));
		return new RuleReadGraph(result);
	}

	/**
	 * Returns what is wrong with the references among the rule files: a {@code depends-on} entry that names no rule file,
	 * a reference in a text to a rule file that does not exist, a kind of next action whose index does not exist, and a
	 * cycle of prerequisites, which no order of reads satisfies. A rule that its text routes back to is no problem,
	 * because a reader who holds a rule does not read it again.
	 *
	 * @return one line for each problem, empty if there is none
	 */
	List<String> problems()
	{
		Set<String> names = new TreeSet<>();
		for (String file : files.keySet())
			names.add(fileName(file));

		List<String> result = new ArrayList<>();
		for (Map.Entry<String, RuleFile> file : files.entrySet())
		{
			String name = file.getKey();
			for (String reference : file.getValue().prerequisites())
			{
				if (!files.containsKey(RuleRoutingText.resolve(directory(name), reference)))
					result.add(name + ": depends-on names no rule file: " + reference);
			}
			Matcher matcher = REFERENCE.matcher(file.getValue().body());
			while (matcher.find())
			{
				String reference = matcher.group(1);
				if (isBroken(name, reference, names))
					result.add(name + ": names no rule file: " + reference);
			}
		}
		for (Map.Entry<String, List<String>> kind : kindIndexes.entrySet())
		{
			for (String index : kind.getValue())
			{
				if (!files.containsKey(index))
					result.add("Kind " + kind.getKey() + " names no index file: " + index);
			}
		}
		Set<String> checked = new TreeSet<>();
		for (String file : files.keySet())
			findCycles(file, new ArrayList<>(), checked, result);
		return result;
	}

	/**
	 * Checks whether a reference is meant to name a rule file and names none. A reference that starts with {@code ../}
	 * is meant to name one only when some rule file has its file name, because a rule can give an example path.
	 *
	 * @param file      the file that holds the reference
	 * @param reference the reference
	 * @param fileNames the file names of the rule files
	 * @return {@code true} if the reference is broken
	 */
	private boolean isBroken(String file, String reference, Set<String> fileNames)
	{
		String target = resolve(directory(file), reference);
		if (target == null || files.containsKey(target))
			return false;
		return reference.startsWith("./") || reference.startsWith(PLUGIN_RULES) ||
			(reference.startsWith("../") && fileNames.contains(fileName(reference)));
	}

	/**
	 * Adds a problem for each cycle of prerequisites that a depth-first walk from a rule file finds.
	 *
	 * @param file     the rule file
	 * @param path     the rule files that led to it
	 * @param checked  the rule files whose prerequisites have all been walked
	 * @param problems the problems to add to
	 */
	private void findCycles(String file, List<String> path, Set<String> checked, List<String> problems)
	{
		if (checked.contains(file) || !files.containsKey(file))
			return;
		int start = path.indexOf(file);
		if (start >= 0)
		{
			List<String> cycle = new ArrayList<>(path.subList(start, path.size()));
			cycle.add(file);
			problems.add("Prerequisite cycle: " + String.join(" -> ", cycle));
			return;
		}
		path.add(file);
		for (String prerequisite : prerequisites(file))
			findCycles(prerequisite, path, checked, problems);
		path.removeLast();
		checked.add(file);
	}

	/**
	 * Returns a rule file's text.
	 *
	 * @param file the rule file
	 * @return its text without frontmatter and comments
	 * @throws IllegalArgumentException if {@code file} is not a rule file of this graph
	 */
	String body(String file)
	{
		return file(file).body();
	}

	/**
	 * Returns the rule files that must be read before a rule file.
	 *
	 * @param file the rule file
	 * @return the prerequisites, in the order that the file declares them
	 * @throws IllegalArgumentException if {@code file} is not a rule file of this graph
	 */
	List<String> prerequisites(String file)
	{
		String directory = directory(file);
		return file(file).prerequisites().stream().
			map(reference -> RuleRoutingText.resolve(directory, reference)).toList();
	}

	/**
	 * Indicates whether every context holds a rule file from its start.
	 *
	 * @param file the rule file
	 * @return {@code true} if every context holds it
	 * @throws IllegalArgumentException if {@code file} is not a rule file of this graph
	 */
	boolean isHeldFromStart(String file)
	{
		boolean isPathScoped = file(file).pathScoped();
		return !(file.startsWith("include/") || isPathScoped);
	}

	/**
	 * Refuses paths that name no rule file of this graph.
	 *
	 * @param paths the paths, relative to the plugin's {@code rules} directory
	 * @throws NullPointerException     if {@code paths} is null
	 * @throws IllegalArgumentException if a path names no rule file of this graph
	 */
	void requireRuleFiles(Set<String> paths)
	{
		requireThat(files.keySet(), "files").containsAll(paths, "paths");
	}

	/**
	 * Returns the area indexes of a kind of next action.
	 *
	 * @param kind the kind, such as {@code code}
	 * @return the indexes, in the order that the eager index names them
	 * @throws IllegalArgumentException if the eager index declares no such kind
	 */
	List<String> indexes(String kind)
	{
		requireThat(kindIndexes.keySet(), "kinds").contains(kind);
		return kindIndexes.get(kind);
	}

	/**
	 * Returns the rule files that a context can reach before it reads anything: the path-scoped rule files, and those
	 * that a path-scoped rule file or a rule file held from its start tells the reader to load.
	 *
	 * @return a new set of the rule files, sorted
	 */
	Set<String> routedAtStart()
	{
		Set<String> result = new TreeSet<>();
		for (Map.Entry<String, RuleFile> file : files.entrySet())
		{
			String name = file.getKey();
			boolean isReadByPath = file.getValue().pathScoped() && !name.startsWith("include/");
			if (isReadByPath)
				result.add(name);
			if (isReadByPath || isHeldFromStart(name))
				result.addAll(instructed.get(name));
		}
		return result;
	}

	/**
	 * Returns the rule files that a file's text tells its reader to load.
	 *
	 * @param file the file
	 * @return the rule files, without area indexes and rules that every context holds from its start
	 * @throws IllegalArgumentException if {@code file} is not a rule file of this graph
	 */
	Set<String> routedBy(String file)
	{
		requireThat(files.keySet(), "files").contains(file);
		return instructed.get(file);
	}

	/**
	 * Returns the rule files that some chain of reads leads to: those routed at a context's start or by the area index of
	 * some kind, and then those that each of them tells its reader to load or requires.
	 *
	 * @return a new set of the rule files, sorted, without area indexes and rules that every context holds from its start
	 */
	Set<String> routed()
	{
		Deque<String> pending = new ArrayDeque<>(routedAtStart());
		for (List<String> indexes : kindIndexes.values())
		{
			for (String index : indexes)
				pending.addAll(instructed.getOrDefault(index, Set.of()));
		}

		Set<String> result = new TreeSet<>();
		while (!pending.isEmpty())
		{
			String file = pending.remove();
			if (result.add(file))
			{
				pending.addAll(instructed.get(file));
				pending.addAll(prerequisites(file));
			}
		}
		result.removeIf(this::isHeldFromStart);
		return result;
	}

	/**
	 * Returns the files under {@code include/}, area indexes excepted, that no chain of recognized routes reaches, so
	 * that {@link #routed()} lacks them.
	 *
	 * @return the files, sorted
	 */
	List<String> unrouted()
	{
		Set<String> routed = routed();
		return files.keySet().stream().
			filter(file -> file.startsWith("include/") && !(isIndex(file) || routed.contains(file))).
			toList();
	}

	/**
	 * Returns a rule file.
	 *
	 * @param file the file's path
	 * @return the rule file
	 * @throws IllegalArgumentException if {@code file} is not a rule file of this graph
	 */
	private RuleFile file(String file)
	{
		requireThat(files.keySet(), "files").contains(file);
		return files.get(file);
	}

	/**
	 * Returns the rule files that a file's text tells its reader to load. A reference that the text negates, such as one
	 * after "do not load", or that no reading verb of its sentence governs, is no instruction.
	 *
	 * @param file the file
	 * @return the rule files, without area indexes and rules that every context holds from its start
	 */
	private Set<String> instructedBy(String file)
	{
		Set<String> result = new LinkedHashSet<>();
		for (String paragraph : PARAGRAPH_BREAK.split(files.get(file).body()))
		{
			String text = RuleRoutingText.collapse(paragraph);
			Matcher reference = REFERENCE.matcher(text);
			while (reference.find())
			{
				String target = resolve(directory(file), reference.group(1));
				boolean isRoutable = target != null && files.containsKey(target) &&
					!(isIndex(target) || isHeldFromStart(target));
				if (isRoutable && tellsToRead(text.substring(0, reference.start())))
					result.add(target);
			}
		}
		return Collections.unmodifiableSet(result);
	}

	/**
	 * Checks whether the text before a reference tells the reader to read it.
	 *
	 * @param preceding the text of the reference's paragraph before it
	 * @return {@code true} if the reference's sentence has a reading verb before it and the last such verb is not negated
	 */
	private static boolean tellsToRead(String preceding)
	{
		String[] sentences = SENTENCE_END.split(preceding.replaceAll("`[^`]*`", "X"), -1);
		Matcher verb = READ_VERB.matcher(sentences[sentences.length - 1]);
		boolean result = false;
		while (verb.find())
			result = verb.group(1) == null;
		return result;
	}

	/**
	 * Resolves a reference.
	 *
	 * @param directory the directory of the file that holds the reference, relative to the plugin's {@code rules}
	 *                  directory
	 * @param reference the reference
	 * @return {@code null} if the reference names a file outside the plugin's {@code rules} directory by a variable or
	 *         an absolute path
	 */
	private static String resolve(String directory, String reference)
	{
		if (reference.startsWith(PLUGIN_RULES))
			return reference.substring(PLUGIN_RULES.length());
		if (reference.startsWith("$") || reference.startsWith("/") || reference.startsWith("~"))
			return null;
		return RuleRoutingText.resolve(directory, reference);
	}

	/**
	 * Indicates whether a rule file is an area index.
	 *
	 * @param file the rule file
	 * @return {@code true} if it is an area index
	 */
	private static boolean isIndex(String file)
	{
		return file.startsWith(RuleRoutingText.AREA_DIRECTORY + "/");
	}

	/**
	 * Returns the directory of a rule file.
	 *
	 * @param file the rule file
	 * @return the directory, relative to the plugin's {@code rules} directory
	 */
	private static String directory(String file)
	{
		return file.substring(0, Math.max(file.lastIndexOf('/'), 0));
	}

	/**
	 * Returns the last component of a path.
	 *
	 * @param path the path, with {@code /} between its components
	 * @return the file name
	 */
	private static String fileName(String path)
	{
		return path.substring(path.lastIndexOf('/') + 1);
	}
}
