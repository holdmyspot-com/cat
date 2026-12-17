package com.holdmyspot.cat.codex.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.codex.optimizer.CodexSessions;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.StoryExpansion;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStoryReader;
import com.holdmyspot.cat.common.runner.HarnessCapacity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks that Codex expands a trial story into the activity that Codex records for it.
 */
public final class CodexStoryExpanderTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Path RESOURCES = Path.of("src/test/resources/optimizer");
	private static final Pattern THREAD = Pattern.compile(
		"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

	/**
	 * Creates the test.
	 */
	public CodexStoryExpanderTest()
	{
	}

	/**
	 * Verifies that the story written for the recorded trial of two children expands to the child activity that
	 * codex-cli 0.160.0 recorded, after each thread identity is replaced by a placeholder in order of first use: the
	 * starts, the ends, the launch of each child, what each child said and what the root received. The recording's
	 * other tools, which a story has no step for, are left out of both sides.
	 *
	 * @throws IOException if a fixture cannot be read
	 */
	@Test
	public void roundTripsChildren() throws IOException
	{
		// Requirement: R-I209
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-story-"));
			CodexSessions sessions = sessions(jvm, root);
			SessionEvidence recorded = sessions.readEvidence(Path.of(
				"src/test/resources/optimizer/two-children/transcript.jsonl"));
			SessionEvidence expanded = expand(sessions, "round-trip", story("two-children.story.json"));
			requireThat(masked(childActivity(expanded)), "childActivity").isEqualTo(masked(childActivity(recorded)));
		}
	}

	/**
	 * Verifies that Codex drops the text that it records only in encrypted form: a child's assignment, in the start and
	 * in the launch, and the text of its end.
	 *
	 * @throws IOException if a story cannot be read
	 */
	@Test
	public void childTextsAreEmpty() throws IOException
	{
		// Requirement: R-I209
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexSessions sessions = sessions(jvm, cleanup.add(Files.createTempDirectory("cat-codex-story-")));
			SessionEvidence evidence = expand(sessions, "texts", story("two-children.story.json"));

			List<SessionEvidence.ChildEvent> events = evidence.entries().stream().
				filter(SessionEvidence.ChildEvent.class::isInstance).map(SessionEvidence.ChildEvent.class::cast).toList();
			requireThat(events.stream().filter(event -> event.kind() == SessionEvidence.ChildEvent.Kind.STARTED).
				map(SessionEvidence.ChildEvent::text).toList(), "startTexts").isEqualTo(List.of("", ""));
			requireThat(events.stream().filter(event -> event.kind() == SessionEvidence.ChildEvent.Kind.ENDED).
				map(SessionEvidence.ChildEvent::text).toList(), "endTexts").isEqualTo(List.of("", ""));
			requireThat(evidence.entries(), "launches").contains(
				new SessionEvidence.Tool(1, "root", "spawn_agent", "", false, null, ""));
			requireThat(evidence.entries().toString(), "assignment").doesNotContain("Answer where Acme");
		}
	}

	/**
	 * Verifies that Codex records a command as {@code /bin/bash -lc} with the script, which is quoted only when it holds
	 * a character that the shell would read, and that an embedded single quote is escaped.
	 *
	 * @throws IOException if a story cannot be read
	 */
	@Test
	public void wrapsCommandInBashLc() throws IOException
	{
		// Requirement: R-I209
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			CodexSessions sessions = sessions(jvm, cleanup.add(Files.createTempDirectory("cat-codex-story-")));
			TrialStory story = TrialStoryReader.read(JSON.readTree("""
				[[{"step":"run_command","command":"true"},
				{"step":"run_command","command":"cat AGENTS.md && ls -la","output":"x","exit_status":2},
				{"step":"run_command","command":"echo 'hi'"},
				{"step":"write_message","text":"done"}]]"""), "The story ");

			List<SessionEvidence.Tool> tools = expand(sessions, "bash", story).entries().stream().
				filter(SessionEvidence.Tool.class::isInstance).map(SessionEvidence.Tool.class::cast).toList();

			requireThat(tools, "tools").isEqualTo(List.of(
				new SessionEvidence.Tool(1, "root", "commandExecution", "/bin/bash -lc true", true, 0, ""),
				new SessionEvidence.Tool(1, "root", "commandExecution", "/bin/bash -lc 'cat AGENTS.md && ls -la'", true,
					2, "x"),
				new SessionEvidence.Tool(1, "root", "commandExecution", "/bin/bash -lc 'echo '\\''hi'\\'''", true, 0,
					"")));
		}
	}

	/**
	 * Reads a story from the test resources.
	 *
	 * @param name the resource file name
	 * @return the story
	 * @throws IOException if the story cannot be read
	 */
	private static TrialStory story(String name) throws IOException
	{
		return TrialStoryReader.read(JSON.readTree(Files.readString(RESOURCES.resolve(name), UTF_8)), "The story ");
	}

	/**
	 * Returns a port whose session folders are below a directory.
	 *
	 * @param jvm  the borrowed process scope
	 * @param root the directory
	 * @return the port
	 */
	private static CodexSessions sessions(TestJvmScope jvm, Path root)
	{
		return new CodexSessions(new RunnerSessions.Settings(jvm, root, root, List::of, false, Map.of(), root,
			HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer()));
	}

	/**
	 * Expands one story.
	 *
	 * @param sessions the harness sessions
	 * @param trialId  the trial's identifier
	 * @param story    the story
	 * @return the activity
	 * @throws IOException if the harness cannot expand the story
	 */
	private static SessionEvidence expand(CodexSessions sessions, String trialId, TrialStory story) throws IOException
	{
		StoryExpansion expansion = sessions.expandStories(List.of(new IdentifiedStory(trialId, story)));
		requireThat(expansion.refusals(), "refusals").isEmpty();
		return expansion.activities().get(trialId);
	}

	/**
	 * Returns the entries that a story can state about children: starts, ends, receipts, launches and the messages of
	 * the children.
	 *
	 * @param evidence the activity
	 * @return the entries as text
	 */
	private static String childActivity(SessionEvidence evidence)
	{
		return evidence.entries().stream().filter(entry -> entry instanceof SessionEvidence.ChildEvent ||
			entry instanceof SessionEvidence.Tool tool && tool.tool().equals("spawn_agent") ||
			entry instanceof SessionEvidence.Assistant assistant && !assistant.agent().equals("root")).
			map(Object::toString).reduce("", (left, right) -> left + right + "\n");
	}

	/**
	 * Replaces each thread identity by a placeholder, in order of first use.
	 *
	 * @param text the text
	 * @return the masked text
	 */
	private static String masked(String text)
	{
		Map<String, String> names = new HashMap<>();
		Matcher matcher = THREAD.matcher(text);
		StringBuilder result = new StringBuilder();
		while (matcher.find())
		{
			String placeholder = names.computeIfAbsent(matcher.group(), _ -> "<thread-" + names.size() + ">");
			matcher.appendReplacement(result, Matcher.quoteReplacement(placeholder));
		}
		matcher.appendTail(result);
		return result.toString();
	}
}
