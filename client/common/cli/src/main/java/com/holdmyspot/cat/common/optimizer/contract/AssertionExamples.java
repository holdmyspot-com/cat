package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.optimizer.evidence.ActivityFile;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns the files of a prompt test's assertion example into the trial record that the assertion reads.
 */
public final class AssertionExamples
{
	private static final Pattern INVALID_FILE_NAME = Pattern.compile("[/\\\\:*?\"<>|\\p{Cntrl}]");

	/**
	 * Chooses the case that supplies the example's placeholder values.
	 *
	 * @param draftCases    the test cases, in the order the author wrote them
	 * @param boundaryClass the passing example's boundary class, or null for a failing example
	 * @return the first written case of the class, or the first written case for a failing example
	 * @throws NullPointerException if {@code draftCases} is null
	 * @throws IllegalArgumentException if no case matches the example
	 */
	public static TestCase selectCase(List<TestCase> draftCases, String boundaryClass)
	{
		requireThat(draftCases, "draftCases").isNotNull();
		for (TestCase testCase : draftCases)
		{
			if (boundaryClass == null || boundaryClass.equals(testCase.boundaryClass()))
				return testCase;
		}
		if (boundaryClass == null)
			throw new IllegalArgumentException("No draft test case for a failing assertion example");
		throw new IllegalArgumentException("No draft test case for assertion example of class " + boundaryClass);
	}

	/**
	 * Renders one assertion example. The caller keeps the scratch area and any default initial project available while
	 * using the record.
	 *
	 * @param json                  the process mapper
	 * @param turns                 the number of turns of the draft scenario
	 * @param testCase              the written case selected for the example
	 * @param exampleFiles          the regular files of the example, keyed by paths relative to its directory
	 * @param exampleDirectories    the directories of the example, including any empty directories, as relative paths
	 * @param defaultInitialProject the staged trial workspace of the case, or null if the example has an initial project
	 * @param scratch               a private, empty directory for rendered project files
	 * @return the normalized evidence available to a trial's assertion tools
	 * @throws NullPointerException     if a required argument is null
	 * @throws IllegalArgumentException if {@code turns} is negative
	 * @throws IOException              if the example is malformed or its files cannot be read or written
	 */
	public static RecordedTrial render(JsonMapper json, int turns, TestCase testCase, Map<String, Path> exampleFiles,
		Set<String> exampleDirectories, Path defaultInitialProject, Path scratch) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(turns, "turns").isGreaterThanOrEqualTo(0);
		requireThat(testCase, "testCase").isNotNull();
		requireThat(exampleFiles, "exampleFiles").isNotNull();
		requireThat(exampleDirectories, "exampleDirectories").isNotNull();
		requireThat(scratch, "scratch").isNotNull();
		if (!Files.isDirectory(scratch, LinkOption.NOFOLLOW_LINKS))
			throw new IOException("Assertion example scratch directory is missing or is a link: " + scratch);
		Map<String, String> textByName = PromptTest.textByName(testCase);
		List<List<String>> replies = replies(json, exampleFiles.get("replies.json"), turns, textByName);
		Path activitySource = exampleFiles.get(ActivityFile.EXAMPLE_NAME);
		SessionEvidence activity;
		if (activitySource == null)
			activity = new SessionEvidence(List.of());
		else
		{
			activity = ActivityFile.read(json, activitySource, text -> Placeholders.fillScenario(text, textByName));
			requireCatForm(json, activity);
		}
		Path initial = defaultInitialProject;
		if (exampleDirectories.contains("initial"))
			initial = snapshot("initial", null, scratch, exampleFiles, exampleDirectories, testCase, textByName);
		else if (initial == null || !Files.isDirectory(initial, LinkOption.NOFOLLOW_LINKS))
			throw new IOException("Missing staged initial project for assertion example: " + initial);
		Path project = initial;
		if (exampleDirectories.contains("project"))
			project = snapshot("project", initial, scratch, exampleFiles, exampleDirectories, testCase, textByName);
		return new RecordedTrial(replies, activity, initial, project);
	}

	/**
	 * Refuses an example activity that is not in the form that CAT writes for a trial of either harness. CAT names the
	 * main agent {@code root} and writes its assistant entries as position markers with empty text, so that its reply
	 * text is only in {@code replies.json}; an example in another form would pass a tool that no trial of either
	 * harness can pass. CAT also records a shell command as the command text alone, with no working directory, so an
	 * example that writes a command as a JSON object of command and working directory is refused for the same reason.
	 *
	 * @param json     the process mapper
	 * @param activity the example's activity
	 * @throws IOException if an entry names an agent that is neither the main agent nor the child of a child event, a
	 *                     main-agent assistant entry has text, or a shell command's input is a JSON object
	 */
	public static void requireCatForm(JsonMapper json, SessionEvidence activity) throws IOException
	{
		Set<String> children = new HashSet<>();
		for (SessionEvidence.Entry entry : activity.entries())
		{
			if (entry instanceof SessionEvidence.ChildEvent event)
				children.add(event.child());
		}
		int number = 0;
		for (SessionEvidence.Entry entry : activity.entries())
		{
			++number;
			String agent = entry.agent();
			String type = type(entry);
			if (!agent.equals(SessionEvidence.ROOT_AGENT) && !children.contains(agent))
			{
				throw new IOException("activity.json entry " + number + " (" + type + ") names its agent \"" + agent +
					"\", which is neither the main agent nor a child. CAT names the main agent \"" +
					SessionEvidence.ROOT_AGENT + "\" on both harnesses, so name the main agent \"" +
					SessionEvidence.ROOT_AGENT + "\" here; if the entry belongs to a child, add a child_event entry whose " +
					"child is \"" + agent + "\".");
			}
			if (entry instanceof SessionEvidence.Assistant assistant && agent.equals(SessionEvidence.ROOT_AGENT) &&
				!assistant.text().isEmpty())
			{
				throw new IOException("activity.json entry " + number + " (assistant) of the main agent \"" +
					SessionEvidence.ROOT_AGENT + "\" has text. CAT writes the main agent's assistant entries as position " +
					"markers with empty text and keeps its reply text only in replies.json, so set the text to empty and " +
					"write the reply in replies.json.");
			}
			if (entry instanceof SessionEvidence.Tool tool && tool.command() && isJsonObject(json, tool.input()))
			{
				throw new IOException("activity.json entry " + number + " (tool) is a shell command whose input is a JSON " +
					"object. CAT records a shell command's input as the command text alone, as the harness reported it, " +
					"such as Codex's /bin/bash -lc '<script>' or the command of Claude Code's Bash call, and it records " +
					"no working directory, so set the input to the command text and do not decide a path from a " +
					"working directory.");
			}
		}
	}

	/**
	 * Returns whether a shell command's input is a JSON object.
	 *
	 * @param json  the process mapper
	 * @param input the command's input
	 * @return {@code true} if the input parses as a JSON object
	 */
	private static boolean isJsonObject(JsonMapper json, String input)
	{
		if (!input.stripLeading().startsWith("{"))
			return false;
		try
		{
			return json.readTree(input).isObject();
		}
		catch (JacksonException _)
		{
			return false;
		}
	}

	/**
	 * Returns an entry's {@code type} in {@code activity.json}.
	 *
	 * @param entry the entry
	 * @return the type name
	 */
	private static String type(SessionEvidence.Entry entry)
	{
		return switch (entry)
		{
			case SessionEvidence.Tool _ -> "tool";
			case SessionEvidence.CommandEnd _ -> "command_end";
			case SessionEvidence.Hook _ -> "hook";
			case SessionEvidence.Assistant _ -> "assistant";
			case SessionEvidence.ChildEvent _ -> "child_event";
		};
	}

	/**
	 * Reads one list of messages per turn. Substitution happens in each parsed message so that a value is ordinary
	 * message text even when it contains JSON punctuation.
	 *
	 * @param json       the process mapper
	 * @param source     the example's replies file, or null if the example omits it
	 * @param turns      the number of turns in the scenario
	 * @param textByName the case's text substitutions
	 * @return the replies in turn order, with an empty list for any omitted turn
	 * @throws IOException if the replies cannot be read or do not match the scenario's turns
	 */
	private static List<List<String>> replies(JsonMapper json, Path source, int turns, Map<String, String> textByName)
		throws IOException
	{
		List<List<String>> replies = new ArrayList<>(turns);
		if (source != null)
		{
			try (InputStream input = openRegularFile(source))
			{
				JsonNode document = json.readTree(input);
				if (document == null || !document.isArray() || document.size() > turns)
					throw new IOException("Expected at most " + turns + " reply arrays in " + source);
				for (JsonNode turn : document)
				{
					if (!turn.isArray())
						throw new IOException("Expected an array of messages for each turn in " + source);
					List<String> messages = new ArrayList<>();
					for (JsonNode message : turn)
					{
						if (!message.isString())
							throw new IOException("Expected a text message in " + source);
						messages.add(Placeholders.fillScenario(message.stringValue(), textByName));
					}
					replies.add(messages);
				}
			}
			catch (JacksonException e)
			{
				throw new IOException("Invalid replies in " + source, e);
			}
		}
		while (replies.size() < turns)
			replies.add(List.of());
		return replies;
	}

	/**
	 * Writes an explicit project snapshot, creating its directories and substituting its file names and text. An
	 * example's files carry no mode, so a file is executable if the project before the first turn holds an executable
	 * file at its path.
	 *
	 * @param name               the example's initial or final project directory name
	 * @param before             the project before the first turn, or null if the snapshot is that project
	 * @param scratch            the example's private scratch directory
	 * @param exampleFiles       the example's regular files, keyed by example-relative path
	 * @param exampleDirectories the example's directories, as example-relative paths
	 * @param testCase           the case providing placeholder values
	 * @param textByName         the case's text substitutions
	 * @return the resulting project root
	 * @throws FilledWorkspaceLimitException if the snapshot's filled files hold more than
	 *                                       {@link TestWorkspaces#MAXIMUM_FILLED_BYTES}
	 * @throws IOException                   if a file cannot be rendered
	 */
	private static Path snapshot(String name, Path before, Path scratch, Map<String, Path> exampleFiles,
		Set<String> exampleDirectories, TestCase testCase, Map<String, String> textByName) throws IOException
	{
		Path root = Files.createDirectory(scratch.resolve(name));
		String prefix = name + "/";
		for (String directory : exampleDirectories.stream().filter(path -> path.startsWith(prefix)).sorted().toList())
		{
			Path target = target(root, directory.substring(prefix.length()), textByName);
			Files.createDirectories(target.getParent());
			Files.createDirectory(target);
		}
		FilledWorkspaceSize size = new FilledWorkspaceSize(TestWorkspaces.MAXIMUM_FILLED_BYTES);
		for (Map.Entry<String, Path> file : exampleFiles.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList())
		{
			if (!file.getKey().startsWith(prefix))
				continue;
			Path target = target(root, file.getKey().substring(prefix.length()), textByName);
			Files.createDirectories(target.getParent());
			try (InputStream input = openRegularFile(file.getValue()))
			{
				byte[] bytes = input.readAllBytes();
				String text = PromptTestFiles.utf8(bytes);
				if (text == null)
				{
					size.add(bytes.length, file.getKey());
					Files.write(target, bytes, StandardOpenOption.CREATE_NEW);
				}
				else
				{
					TestWorkspaces.writeText(text, target, file.getKey(), testCase.values(), testCase.expectedOutcome(),
						size);
				}
			}
			if (before == null)
				continue;
			Path earlier = before.resolve(root.relativize(target).toString());
			if (Files.isRegularFile(earlier, LinkOption.NOFOLLOW_LINKS) && PortableFiles.isExecutable(earlier))
				PortableFiles.makeExecutable(target);
		}
		return root;
	}

	/**
	 * Substitutes each component separately so that a case value cannot add a new component or navigate to a parent.
	 *
	 * @param root       the destination snapshot root
	 * @param name       the portable path from the input inventory
	 * @param textByName the case's text substitutions
	 * @return the rendered path within the snapshot
	 * @throws IOException if any name component is invalid
	 */
	private static Path target(Path root, String name, Map<String, String> textByName) throws IOException
	{
		Path target = root;
		for (String component : name.split("/", -1))
		{
			String rendered = Placeholders.fillScenario(component, textByName);
			if (rendered.isEmpty() || rendered.equals(".") || rendered.equals("..") ||
				INVALID_FILE_NAME.matcher(rendered).find())
				throw new IOException("Invalid rendered assertion example path: " + name);
			try
			{
				target = target.resolve(rendered);
			}
			catch (InvalidPathException e)
			{
				throw new IOException("Invalid rendered assertion example path: " + name, e);
			}
		}
		return target;
	}

	/**
	 * Opens an example file checked by the inventory reader without following a link at its path.
	 *
	 * @param source the inventoried source file
	 * @return a stream owned by the caller
	 * @throws IOException if the file is no longer regular or cannot be opened
	 */
	private static InputStream openRegularFile(Path source) throws IOException
	{
		if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS))
			throw new IOException("Expected a regular assertion example file: " + source);
		return Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS);
	}

	/**
	 * Prevents instantiation.
	 */
	private AssertionExamples()
	{
	}
}
