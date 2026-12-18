package com.holdmyspot.cat.claude.optimizer.test;


import com.holdmyspot.cat.common.fakes.test.TestJvmScope;

import com.holdmyspot.cat.common.fakes.test.Yielding;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.claude.optimizer.ClaudeSessions;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.evidence.EvidenceSection;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStory;
import com.holdmyspot.cat.common.optimizer.execution.story.TrialStoryReader;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.port.contract.test.EvaluatorVersionContent;
import com.holdmyspot.cat.common.optimizer.port.contract.test.VersionRegistry;
import com.holdmyspot.cat.common.optimizer.proposal.EvaluatorTemplate;
import com.holdmyspot.cat.common.runner.HarnessCapacity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Guards the evaluator version that {@link ClaudeSessions} declares.
 */
public final class ClaudeEvaluatorVersionTest
{
	/**
	 * The registry of evaluator versions and the hash of the evaluator profile and rendered evidence section of each.
	 */
	private static final Path REGISTRY = Path.of("src/test/resources/optimizer/evaluator-versions.txt");
	/**
	 * The recorded harness events whose evidence section the hash covers.
	 */
	private static final Path EVENTS = Path.of("src/test/resources/optimizer/claude-tool-calls.jsonl");
	/**
	 * The recorded harness events of a root that started a child and waited for its report, whose rendered activity
	 * the hash also covers.
	 */
	private static final Path CHILD = Path.of("src/test/resources/optimizer/claude-child-tool-calls.jsonl");
	/**
	 * The fixed trial story whose expansion the hash also covers, so that changing how Claude expands a story requires a
	 * decision about the version.
	 */
	private static final Path STORY = Path.of("src/test/resources/optimizer/claude-child-tool-calls.story.json");

	/**
	 * Creates the test.
	 */
	public ClaudeEvaluatorVersionTest()
	{
	}

	/**
	 * Verifies that the declared evaluator version is registered with the hash of the evaluator profile, built from the
	 * evaluator profile with a fixed rubric and decision rule, and of the evidence section rendered for recorded
	 * harness events, the activity rendered for a recorded root that started a child and the activity that Claude
	 * expands from a fixed trial story, so that changing any of them
	 * requires a decision about the version.
	 *
	 * @throws IOException if the fixtures or the registry cannot be read
	 */
	@Test
	public void versionMatchesEvaluator() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope())
		{
			// Requirement: R-M1
			// Requirement: R-L25
			// Requirement: R-I210
			// Requirement: R-I220
			try (TemporaryDirectories cleanup = new TemporaryDirectories())
			{
				Path root = cleanup.add(Files.createTempDirectory("cat-claude-evaluator-version-"));
				Path source = Files.createDirectories(root.resolve("source"));
				Path effects = Files.createDirectories(root.resolve("effects"));
				Files.writeString(source.resolve("README.md"), "Before\n", UTF_8);
				Files.writeString(effects.resolve("README.md"), "After\n", UTF_8);
				for (Path file : List.of(source.resolve("README.md"), effects.resolve("README.md")))
					PortableFiles.setMode(file, PosixFilePermissions.fromString("rw-r--r--"));

				RunnerSessions.Settings settings = new RunnerSessions.Settings(jvm, root, root, List::of, false, Map.of(),
					root, HarnessCapacity.unlimited(), Clock.systemUTC(), Yielding.fileReplacer());
				ClaudeSessions sessions = new ClaudeSessions(settings);
				// Session folders differ per nested session, so the hash covers the section with their root replaced. The paths
				// that the section names are written with "/" so that every platform hashes the same content.
				String section = EvidenceSection.render(sessions.readEvidence(EVENTS), EVENTS, effects, source).
					replace(EVENTS.toString(), PortablePaths.text(EVENTS)).
					replace(effects.toString(), "<root>/effects").
					replace(root.toString(), "<root>");
				AssertionEvaluatorProfile evaluator = new EvaluatorTemplate(JsonMapper.builder().build(),
					new TrialProfile("fable", "high")).profile("The reply is brief.", "Pass only if every rubric item holds.");
				// The evaluator version increments when the evaluator prompt text changes.
				requireThat(sessions.evaluatorVersion(), "evaluatorVersion").isEqualTo(23);
				String child = sessions.readEvidence(CHILD).render();
				TrialStory story = TrialStoryReader.read(JsonMapper.builder().build().readTree(
					Files.readString(STORY, UTF_8)), "The story ");
				String expanded = sessions.expandStories(List.of(new IdentifiedStory("evaluator-version", story))).
					activities().get("evaluator-version").render();
				VersionRegistry.requireRegistered(REGISTRY, "evaluator", sessions.evaluatorVersion(),
					VersionRegistry.hash(EvaluatorVersionContent.of(evaluator, section + child + expanded)));
			}
		}
	}
}
