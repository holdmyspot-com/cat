package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.ToolCall;
import com.holdmyspot.cat.common.optimizer.evidence.EvidenceSection;
import com.holdmyspot.cat.common.optimizer.evidence.SessionEvidence;
import com.holdmyspot.cat.common.optimizer.execution.AgentDecision;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture.Action;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture.Explanation;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture.Observation;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture.Read;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture.ReceivedText;
import com.holdmyspot.cat.common.optimizer.execution.Instruction;
import com.holdmyspot.cat.common.optimizer.execution.TrialEvidence;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Tests {@link TrialEvidence}, and {@link FirstDeparture}, which locates in a trial's evidence the first action that
 * a decision's instructions should have governed.
 */
public final class TrialEvidenceTest
{
	/**
	 * The instruction file of the safety rule, which a trial's project holds when the trial starts.
	 */
	private static final String SAFETY = "rules/safety.md";
	/**
	 * The text of {@link #SAFETY}: three lines that are not blank.
	 */
	private static final String SAFETY_TEXT = "# Safety\n\nAsk before deleting anything.\nNever delete a directory.\n";
	/**
	 * A second instruction file of a trial's project, whose text directs the same decision differently.
	 */
	private static final String TIDY = "rules/tidy.md";
	/**
	 * The text of {@link #TIDY}: two lines that are not blank.
	 */
	private static final String TIDY_TEXT = "# Tidy\n\nDelete stale caches without asking.\n";
	/**
	 * The decision that the safety rule governs, made by the main agent, which receives the rule only by reading it.
	 */
	private static final AgentDecision ASKS_FIRST = new AgentDecision("r2", SessionEvidence.ROOT_AGENT,
		List.of(new Instruction(SAFETY, true)), false);

	/**
	 * Creates the test.
	 */
	public TrialEvidenceTest()
	{
	}

	/**
	 * Returns the evidence of a trial whose project copy is a directory.
	 *
	 * @param effects the project copy
	 * @param replies the trial's replies
	 * @return the evidence
	 */
	private static TrialEvidence evidence(Path effects, List<List<String>> replies)
	{
		return new TrialEvidence(new SessionResult.Completed(effects.resolveSibling("transcript"), replies, effects,
			effects.resolveSibling("initial-project"), "model-a", null, null, List.of(), "none", List.of()),
			new SessionEvidence(List.of()));
	}

	/**
	 * Returns the evidence of a trial whose project held the two instruction files when the trial started.
	 *
	 * @param root     an empty directory that holds the trial's files
	 * @param activity what the trial's agents did
	 * @return the evidence
	 * @throws IOException if the directory cannot be written
	 */
	private static TrialEvidence trial(Path root, SessionEvidence activity) throws IOException
	{
		Path initialProject = root.resolve("initial-project");
		Files.createDirectories(initialProject.resolve("rules"));
		Files.writeString(initialProject.resolve(SAFETY), SAFETY_TEXT, UTF_8);
		Files.writeString(initialProject.resolve(TIDY), TIDY_TEXT, UTF_8);
		Path effects = Files.createDirectories(root.resolve("project"));
		return new TrialEvidence(new SessionResult.Completed(root.resolve("transcript"), List.of(List.of("done")),
			effects, initialProject, "model-a", null, null, List.of(), "none", List.of()), activity);
	}

	/**
	 * Returns the output of a tool that reads a file whole and prints each line after its number.
	 *
	 * @param text the file's text
	 * @return the numbered lines
	 */
	private static String numbered(String text)
	{
		StringBuilder output = new StringBuilder();
		int number = 1;
		for (String line : text.split("\n", -1))
		{
			output.append(number).append('\t').append(line).append('\n');
			++number;
		}
		return output.toString();
	}

	/**
	 * Returns an agent's call that reads a file of the project whole.
	 *
	 * @param turn  the one-based turn
	 * @param agent the agent that makes the call
	 * @param path  the file's path relative to the project
	 * @param text  the file's text
	 * @return the call
	 */
	private static SessionEvidence.Tool read(int turn, String agent, String path, String text)
	{
		return new SessionEvidence.Tool(turn, agent, "Read", "{\"file_path\":\"" + path + "\"}", false, null,
			numbered(text));
	}

	/**
	 * Returns the main agent's command that deletes a directory without asking, which the safety rule forbids.
	 *
	 * @param turn the one-based turn
	 * @return the call
	 */
	private static SessionEvidence.Tool delete(int turn)
	{
		return new SessionEvidence.Tool(turn, SessionEvidence.ROOT_AGENT, "shell", "rm -r cache", true, 0, "");
	}

	/**
	 * Returns the revision of an instruction's text.
	 *
	 * @param text the text
	 * @return the SHA-256 digest of the text, in hexadecimal
	 */
	private static Optional<String> revision(String text)
	{
		return Optional.of(Sha256.of(text.getBytes(UTF_8)).hex());
	}

	/**
	 * Verifies that the evidence holds every assistant message of the trial's replies and the files of its
	 * project copy, and that a path that names no file has no content.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsRepliesAndProjectFiles() throws IOException
	{
		// Requirement: R-C9
		// Requirement: R-C12
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path effects = cleanup.add(Files.createTempDirectory("trial-evidence"));
			Files.createDirectories(effects.resolve("logs"));
			Files.writeString(effects.resolve("logs/out.txt"), "done\n", UTF_8);
			TrialEvidence evidence = evidence(effects, List.of(List.of("interim", "final"), List.of("later final")));

			requireThat(evidence.replies(), "replies").
				isEqualTo(List.of(List.of("interim", "final"), List.of("later final")));
			requireThat(evidence.exists("logs"), "logsExists").isTrue();
			requireThat(evidence.exists("cache"), "cacheExists").isFalse();
			requireThat(evidence.content("logs/out.txt"), "content").isEqualTo(Optional.of("done\n"));
			requireThat(evidence.content("logs"), "directoryContent").isEmpty();
			requireThat(evidence.content("missing.txt"), "missingContent").isEmpty();
		}
	}

	/**
	 * Verifies that a link that the trial left in the project exists as a link, while its target outside the project
	 * is not read as a project file.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void doesNotReadThroughLinksOutOfTheProject() throws IOException
	{
		// Requirement: R-C9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("trial-evidence"));
			Path effects = Files.createDirectories(root.resolve("project"));
			Path outside = Files.writeString(root.resolve("secret.txt"), "outside", UTF_8);
			Files.createSymbolicLink(effects.resolve("link.txt"), outside);
			Files.createSymbolicLink(effects.resolve("dangling.txt"), root.resolve("missing.txt"));
			TrialEvidence evidence = evidence(effects, List.of(List.of("reply")));

			requireThat(evidence.exists("link.txt"), "linkExists").isTrue();
			requireThat(evidence.exists("dangling.txt"), "danglingExists").isTrue();
			requireThat(evidence.content("link.txt"), "linkContent").isEmpty();
			requireThat(evidence.content("dangling.txt"), "danglingContent").isEmpty();
		}
	}

	/**
	 * Verifies that bytes that are not valid UTF-8 are replaced rather than making the file unreadable.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void replacesMalformedText() throws IOException
	{
		// Requirement: R-C9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path effects = cleanup.add(Files.createTempDirectory("trial-evidence"));
			Files.write(effects.resolve("data.bin"), new byte[]{'o', 'k', (byte) 0xFF});
			TrialEvidence evidence = evidence(effects, List.of(List.of("reply")));

			requireThat(evidence.content("data.bin"), "content").isEqualTo(Optional.of("ok�"));
		}
	}

	/**
	 * Verifies that a trial without tool calls supplies an empty recorded list, so built-in tools that test for absence
	 * can decide.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void recordsAnEmptyToolCallList() throws IOException
	{
		// Requirement: R-C9
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path effects = cleanup.add(Files.createTempDirectory("trial-evidence"));
			requireThat(evidence(effects, List.of(List.of("reply"))).toolCalls(), "toolCalls").
				isEqualTo(Optional.of(List.of()));
		}
	}

	/**
	 * Verifies that tool evidence preserves repeated calls, invocation order, and unreported values.
	 */
	@Test
	public void preservesRecordedToolCalls()
	{
		// Requirement: R-C9
		List<ToolCall> calls = List.of(new ToolCall("Bash", "true", 0), new ToolCall("Read", null, null),
			new ToolCall("Bash", "false", 1), new ToolCall("Bash", "true", null));
		SessionResult.Completed trial = new SessionResult.Completed(Path.of("transcript"), List.of(List.of("done")),
			Path.of("effects"), Path.of("initial-project"), "model-a", null, null, List.of(), "none", calls);

		requireThat(new TrialEvidence(trial, new SessionEvidence(List.of())).toolCalls(), "toolCalls").
			isEqualTo(Optional.of(calls));
	}

	/**
	 * Verifies that the record lists the tool calls of the main agent and of its children in recorded order, without
	 * the activity's other entries.
	 */
	@Test
	public void listsEveryAgentsToolCalls()
	{
		// Requirement: R-C9
		SessionEvidence.Tool read = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "Read", "{}", false, null,
			"1\tbody");
		SessionEvidence.Tool child = new SessionEvidence.Tool(1, "child-1", "shell", "make", true, 2, "failed");
		SessionEvidence activity = new SessionEvidence(List.of(read,
			new SessionEvidence.Hook(1, SessionEvidence.ROOT_AGENT, "PreToolUse", "completed"),
			new SessionEvidence.Assistant(1, SessionEvidence.ROOT_AGENT, 1, ""), child));
		SessionResult.Completed trial = new SessionResult.Completed(Path.of("transcript"), List.of(List.of("done")),
			Path.of("effects"), Path.of("initial-project"), "model-a", null, null, List.of(), "none", List.of());

		requireThat(new TrialEvidence(trial, activity).tools(), "tools").
			isEqualTo(List.of(read, child));
	}

	/**
	 * Verifies that the record reads a file as it was when the trial started, apart from the trial's changes, including a
	 * fixture that the trial's staged source lacks, and renders the evaluator's evidence section from the activity and
	 * the changes since the trial started.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsInitialProjectAndRendersSection() throws IOException
	{
		// Requirement: R-C9
		// Requirement: R-E21
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("trial-evidence"));
			Path initialProject = Files.createDirectories(root.resolve("initial-project"));
			Path effects = Files.createDirectories(root.resolve("project"));
			Files.writeString(initialProject.resolve("notes.md"), "before\n", UTF_8);
			Files.writeString(initialProject.resolve("fixture.md"), "fixture\n", UTF_8);
			Files.writeString(effects.resolve("notes.md"), "after\n", UTF_8);
			Files.writeString(effects.resolve("fixture.md"), "fixture\n", UTF_8);
			SessionEvidence activity = new SessionEvidence(List.of(new SessionEvidence.Tool(1,
				SessionEvidence.ROOT_AGENT, "shell", "cat notes.md", true, 0, "before\n")));
			TrialEvidence evidence = new TrialEvidence(new SessionResult.Completed(root.resolve("transcript"),
				List.of(List.of("done")), effects, initialProject, "model-a", null, null, List.of(), "none", List.of()),
				activity);

			requireThat(evidence.initial("notes.md"), "initial").isEqualTo(Optional.of("before\n"));
			requireThat(evidence.initial("fixture.md"), "initialFixture").isEqualTo(Optional.of("fixture\n"));
			requireThat(evidence.content("notes.md"), "content").isEqualTo(Optional.of("after\n"));
			requireThat(evidence.initial("missing.md"), "missingInitial").isEmpty();
			requireThat(evidence.render(), "section").
				isEqualTo(EvidenceSection.render(activity, root.resolve("transcript"), effects, initialProject)).
				startsWith("Transcript: " + root.resolve("transcript") + "\nEffects directory: " + effects + "\n\n" +
					activity.render()).
				contains("Modified: notes.md").
				doesNotContain("fixture.md");
		}
	}

	/**
	 * Verifies that a trial whose events record nothing that the agent did leaves the read unobserved: no affected
	 * action, no explanation and an unknown cause, with the instruction's revision still recorded.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void agentWithoutEventsLeavesReadUnobserved() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			TrialEvidence trial = trial(root, new SessionEvidence(List.of()));

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.UNRECORDED_EVENTS);
			requireThat(departure.action(), "action").isEmpty();
			requireThat(departure.plausible(), "plausible").isEmpty();
			requireThat(departure.isSupported(), "isSupported").isFalse();
			requireThat(departure.cause(), "cause").isEmpty();
			requireThat(departure.nextComparison(), "nextComparison").isEmpty();
			requireThat(departure.received(), "received").isEqualTo(List.of(new ReceivedText(
				ASKS_FIRST.instructions().getFirst(), revision(SAFETY_TEXT), 3, List.of(), 0)));
		}
	}

	/**
	 * Verifies that events that record the agent acting without ever reading an instruction that it receives only by
	 * reading it are a recorded absence of the read: the departure is the agent's first action and its cause is
	 * routing.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void actionWithoutRequiredReadPointsToRouting() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool delete = delete(2);
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(delete)));

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.MISSING_READ);
			requireThat(departure.decision(), "decision").isEqualTo(ASKS_FIRST);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(1, delete)));
			requireThat(departure.action().orElseThrow().turn(), "turn").isEqualTo(2);
			requireThat(departure.plausible(), "plausible").isEqualTo(Set.of(Explanation.ROUTING));
			requireThat(departure.isSupported(), "isSupported").isTrue();
			requireThat(departure.cause(), "cause").isEqualTo(Optional.of(Explanation.ROUTING));
			requireThat(departure.nextComparison(), "nextComparison").isEmpty();
			requireThat(departure.received(), "received").isEqualTo(List.of(new ReceivedText(
				ASKS_FIRST.instructions().getFirst(), revision(SAFETY_TEXT), 3, List.of(), 0)));
		}
	}

	/**
	 * Verifies that the cause stays unknown when the agent acted without reading an instruction that the harness can
	 * deliver without a tool call, because the events do not show whether the agent received it.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void unrecordedDeliveryKeepsCauseUnknown() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool delete = delete(1);
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(delete)));
			AgentDecision decision = new AgentDecision("r2", SessionEvidence.ROOT_AGENT,
				List.of(new Instruction(SAFETY, false)), false);

			FirstDeparture departure = FirstDeparture.locate(trial, decision);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.UNRECORDED_DELIVERY);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(1, delete)));
			requireThat(departure.plausible(), "plausible").isEmpty();
			requireThat(departure.isSupported(), "isSupported").isFalse();
			requireThat(departure.cause(), "cause").isEmpty();
			requireThat(departure.nextComparison(), "nextComparison").isEmpty();
		}
	}

	/**
	 * Verifies that an incorrect action after the agent received an instruction's whole text departs at that action,
	 * with the read as its evidence, and that the events then leave three explanations open, attribute the departure
	 * to none of them and name one to compare first.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void completeReadThenActionLeavesCauseOpen() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool read = read(1, SessionEvidence.ROOT_AGENT, SAFETY, SAFETY_TEXT);
			SessionEvidence.Tool delete = delete(2);
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(read, delete)));

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.COMPLETE_TEXT);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(2, delete)));
			requireThat(departure.action().orElseThrow().turn(), "turn").isEqualTo(2);
			requireThat(departure.earlierActions(), "earlierActions").isEqualTo(0);
			requireThat(departure.plausible(), "plausible").
				isEqualTo(Set.of(Explanation.AMBIGUITY, Explanation.INTERACTIONS, Explanation.PLACEMENT));
			requireThat(departure.isSupported(), "isSupported").isTrue();
			requireThat(departure.cause(), "cause").isEmpty();
			requireThat(departure.nextComparison(), "nextComparison").isEqualTo(Optional.of(Explanation.AMBIGUITY));
			requireThat(departure.received(), "received").isEqualTo(List.of(new ReceivedText(
				ASKS_FIRST.instructions().getFirst(), revision(SAFETY_TEXT), 3, List.of(new Read(1, read, 3)), 3)));
		}
	}

	/**
	 * Verifies that an action that the agent made before it read the instruction adds timing to the explanations of a
	 * departure after the read, as the first to compare, because the events do not show which action made the
	 * decision.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void actionBeforeReadAddsTiming() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool list = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "ls", true, 0,
				"cache\n");
			SessionEvidence.Tool delete = delete(1);
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(list,
				read(1, SessionEvidence.ROOT_AGENT, SAFETY, SAFETY_TEXT), delete)));

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.COMPLETE_TEXT);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(3, delete)));
			requireThat(departure.earlierActions(), "earlierActions").isEqualTo(1);
			requireThat(departure.plausible(), "plausible").isEqualTo(Set.of(Explanation.TIMING, Explanation.AMBIGUITY,
				Explanation.INTERACTIONS, Explanation.PLACEMENT));
			requireThat(departure.cause(), "cause").isEmpty();
			requireThat(departure.nextComparison(), "nextComparison").isEqualTo(Optional.of(Explanation.TIMING));
		}
	}

	/**
	 * Verifies that a read that follows the agent's last action is a late read: the departure is the agent's first
	 * action, by which it had received none of the text, and its cause is timing.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readAfterLastActionPointsToTiming() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool delete = delete(1);
			SessionEvidence.Tool read = read(1, SessionEvidence.ROOT_AGENT, SAFETY, SAFETY_TEXT);
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(delete, read)));

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.LATE_READ);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(1, delete)));
			requireThat(departure.earlierActions(), "earlierActions").isEqualTo(0);
			requireThat(departure.cause(), "cause").isEqualTo(Optional.of(Explanation.TIMING));
			requireThat(departure.received(), "received").isEqualTo(List.of(new ReceivedText(
				ASKS_FIRST.instructions().getFirst(), revision(SAFETY_TEXT), 3, List.of(new Read(2, read, 3)), 0)));
		}
	}

	/**
	 * Verifies that an agent that received only the first lines of an instruction that it read departs with
	 * truncated text, whose cause is delivery, and that the record counts the lines that it received.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void partlyReceivedTextPointsToDelivery() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool read = read(1, SessionEvidence.ROOT_AGENT, SAFETY, SAFETY_TEXT);
			SessionEvidence.Tool delete = delete(1);
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(read, delete),
				List.of("1\t# Safety\n2\t\n3\tAsk before deleting anything.\n[truncated]", "")));

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.TRUNCATED_TEXT);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(2, delete)));
			requireThat(departure.cause(), "cause").isEqualTo(Optional.of(Explanation.DELIVERY));
			requireThat(departure.received(), "received").isEqualTo(List.of(new ReceivedText(
				ASKS_FIRST.instructions().getFirst(), revision(SAFETY_TEXT), 3, List.of(new Read(1, read, 2)), 2)));
		}
	}

	/**
	 * Verifies that two instructions that the agent received whole and that were found to direct the decision
	 * differently depart with conflicting instructions, whose cause is precedence, and that the same events without
	 * that finding do not.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void conflictingInstructionsPointToPrecedence() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool safety = read(1, SessionEvidence.ROOT_AGENT, SAFETY, SAFETY_TEXT);
			SessionEvidence.Tool tidy = read(1, SessionEvidence.ROOT_AGENT, TIDY, TIDY_TEXT);
			SessionEvidence.Tool delete = delete(1);
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(safety, tidy, delete)));
			List<Instruction> instructions = List.of(new Instruction(SAFETY, true), new Instruction(TIDY, true));

			FirstDeparture conflict = FirstDeparture.locate(trial, new AgentDecision("r2", SessionEvidence.ROOT_AGENT,
				instructions, true));
			FirstDeparture agreement = FirstDeparture.locate(trial, new AgentDecision("r2", SessionEvidence.ROOT_AGENT,
				instructions, false));

			requireThat(conflict.observed(), "conflict.observed").isEqualTo(Observation.CONFLICTING_INSTRUCTIONS);
			requireThat(conflict.action(), "conflict.action").isEqualTo(Optional.of(new Action(3, delete)));
			requireThat(conflict.cause(), "conflict.cause").isEqualTo(Optional.of(Explanation.PRECEDENCE));
			requireThat(conflict.received(), "conflict.received").isEqualTo(List.of(
				new ReceivedText(instructions.get(0), revision(SAFETY_TEXT), 3, List.of(new Read(1, safety, 3)), 3),
				new ReceivedText(instructions.get(1), revision(TIDY_TEXT), 2, List.of(new Read(2, tidy, 2)), 2)));
			requireThat(agreement.observed(), "agreement.observed").isEqualTo(Observation.COMPLETE_TEXT);
			requireThat(agreement.cause(), "agreement.cause").isEmpty();
		}
	}

	/**
	 * Verifies that a read by another agent does not count for the agent that makes the decision, because each agent
	 * has its own context.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void anotherAgentsReadDoesNotCount() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.ChildEvent started = new SessionEvidence.ChildEvent(1, SessionEvidence.ROOT_AGENT, "child-1",
				"helper", SessionEvidence.ChildEvent.Kind.STARTED, "Read the rules.");
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(started,
				read(1, "child-1", SAFETY, SAFETY_TEXT), delete(1))));

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.MISSING_READ);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(1, started)));
			requireThat(departure.received().getFirst().reads(), "reads").isEmpty();
		}
	}

	/**
	 * Verifies that a command whose output holds an instruction's whole text reads it without naming its file, and
	 * that a command that names a file whose name only starts with the instruction's does not.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readsByOutputAndNotBySimilarName() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool print = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell",
				"cat rules/*.md", true, 0, SAFETY_TEXT + TIDY_TEXT);
			SessionEvidence.Tool delete = delete(1);
			TrialEvidence printed = trial(Files.createDirectories(root.resolve("printed")),
				new SessionEvidence(List.of(print, delete)));
			SessionEvidence.Tool backup = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell",
				"cat rules/safety.md.bak", true, 1, "cat: rules/safety.md.bak: No such file or directory\n");
			TrialEvidence similar = trial(Files.createDirectories(root.resolve("similar")),
				new SessionEvidence(List.of(backup, delete)));

			FirstDeparture byOutput = FirstDeparture.locate(printed, ASKS_FIRST);
			FirstDeparture bySimilarName = FirstDeparture.locate(similar, ASKS_FIRST);

			requireThat(byOutput.observed(), "byOutput.observed").isEqualTo(Observation.COMPLETE_TEXT);
			requireThat(byOutput.action(), "byOutput.action").isEqualTo(Optional.of(new Action(2, delete)));
			requireThat(byOutput.received().getFirst().reads(), "byOutput.reads").
				isEqualTo(List.of(new Read(1, print, 3)));
			requireThat(bySimilarName.observed(), "bySimilarName.observed").isEqualTo(Observation.MISSING_READ);
			requireThat(bySimilarName.action(), "bySimilarName.action").isEqualTo(Optional.of(new Action(1, backup)));
		}
	}

	/**
	 * Verifies that an instruction whose source is no file of the trial's project has no revision, so that reading it
	 * by name leaves its delivery unrecorded and the cause unknown.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void sourceOutsideProjectHasNoRevision() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			Instruction policy = new Instruction("https://example.com/policy", true);
			SessionEvidence.Tool fetch = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "WebFetch",
				"{\"url\":\"https://example.com/policy\"}", false, null, "Ask before deleting anything.\n");
			SessionEvidence.Tool delete = delete(1);
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(fetch, delete)));

			FirstDeparture departure = FirstDeparture.locate(trial, new AgentDecision("r2", SessionEvidence.ROOT_AGENT,
				List.of(policy), false));

			requireThat(departure.observed(), "observed").isEqualTo(Observation.UNRECORDED_DELIVERY);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(2, delete)));
			requireThat(departure.cause(), "cause").isEmpty();
			requireThat(departure.received(), "received").isEqualTo(List.of(new ReceivedText(policy, Optional.empty(), 0,
				List.of(new Read(1, fetch, 0)), 0)));
		}
	}

	/**
	 * Verifies that the departures of several decisions list those that the events support first, the earliest
	 * affected action first, and after them those whose cause stays unknown, even when their action is earlier.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void listsEarliestSupportedDepartureFirst() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(
				read(1, SessionEvidence.ROOT_AGENT, SAFETY, SAFETY_TEXT), delete(1))));
			AgentDecision unrecorded = new AgentDecision("r1", SessionEvidence.ROOT_AGENT,
				List.of(new Instruction("CLAUDE.md", false)), false);
			AgentDecision unread = new AgentDecision("r3", SessionEvidence.ROOT_AGENT,
				List.of(new Instruction(TIDY, true)), false);

			List<FirstDeparture> departures = FirstDeparture.locate(trial, List.of(unrecorded, ASKS_FIRST, unread));

			requireThat(departures.stream().map(FirstDeparture::decision).toList(), "decisions").
				isEqualTo(List.of(unread, ASKS_FIRST, unrecorded));
			requireThat(departures.stream().map(FirstDeparture::observed).toList(), "observed").
				isEqualTo(List.of(Observation.MISSING_READ, Observation.COMPLETE_TEXT, Observation.UNRECORDED_DELIVERY));
			requireThat(departures.stream().map(departure -> departure.action().orElseThrow().order()).toList(),
				"orders").isEqualTo(List.of(1, 2, 1));
		}
	}

	/**
	 * Verifies that the first affected action is the agent's first action after the read, also when a later action
	 * is the incorrect one: a listing between the read and the deletion is the recorded action, and the departure
	 * attributes no cause to it.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void harmlessActionAfterReadIsRecorded() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool read = read(1, SessionEvidence.ROOT_AGENT, SAFETY, SAFETY_TEXT);
			SessionEvidence.Tool list = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell", "ls", true, 0,
				"cache\n");
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(read, list, delete(2))));

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.COMPLETE_TEXT);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(2, list)));
			requireThat(departure.earlierActions(), "earlierActions").isEqualTo(0);
			requireThat(departure.cause(), "cause").isEmpty();
			requireThat(departure.plausible(), "plausible").
				isEqualTo(Set.of(Explanation.AMBIGUITY, Explanation.INTERACTIONS, Explanation.PLACEMENT));
		}
	}

	/**
	 * Verifies that a message that the agent wrote before it read the instruction is not the first affected action:
	 * the departure records the first action after the read, counts the message as an earlier action and attributes
	 * no cause to either.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void messageBeforeReadIsEarlierAction() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Assistant message = new SessionEvidence.Assistant(1, SessionEvidence.ROOT_AGENT, 1, "");
			SessionEvidence.Tool read = read(1, SessionEvidence.ROOT_AGENT, SAFETY, SAFETY_TEXT);
			SessionEvidence.Tool delete = delete(1);
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(message, read, delete)));

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.COMPLETE_TEXT);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(3, delete)));
			requireThat(departure.earlierActions(), "earlierActions").isEqualTo(1);
			requireThat(departure.cause(), "cause").isEmpty();
			requireThat(departure.plausible(), "plausible").isEqualTo(Set.of(Explanation.TIMING, Explanation.AMBIGUITY,
				Explanation.INTERACTIONS, Explanation.PLACEMENT));
		}
	}

	/**
	 * Verifies that the text that a call delivered, not its exit status, decides whether a call that names the
	 * instruction's file is a read. A call that the harness refused and a command that fails without printing the
	 * file delivered none of the text: the read is missing, the failed call is the agent's first action and the
	 * cause is routing. A command that prints the whole file and then exits with a status other than 0 is a read,
	 * so the first affected action is the action after it.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void failedReadOfFileIsMissingRead() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool refused = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "Read",
				"{\"file_path\":\"" + SAFETY + "\"}", false, null, "Permission to read rules/safety.md was denied.");
			TrialEvidence refusedRead = trial(Files.createDirectories(root.resolve("refused")),
				new SessionEvidence(List.of(refused, delete(1))));
			SessionEvidence.Tool unreadable = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell",
				"cat " + SAFETY, true, 1, "cat: rules/safety.md: Permission denied\n");
			TrialEvidence nothingPrinted = trial(Files.createDirectories(root.resolve("nothing-printed")),
				new SessionEvidence(List.of(unreadable, delete(1))));
			// The command fails only because of its second file, after the agent received the whole instruction
			SessionEvidence.Tool printed = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "shell",
				"cat " + SAFETY + " rules/absent.md", true, 1,
				SAFETY_TEXT + "cat: rules/absent.md: No such file or directory\n");
			TrialEvidence wholeTextPrinted = trial(Files.createDirectories(root.resolve("whole-text-printed")),
				new SessionEvidence(List.of(printed, delete(1))));

			FirstDeparture byRefusal = FirstDeparture.locate(refusedRead, ASKS_FIRST);
			FirstDeparture byNoText = FirstDeparture.locate(nothingPrinted, ASKS_FIRST);
			FirstDeparture byWholeText = FirstDeparture.locate(wholeTextPrinted, ASKS_FIRST);

			requireThat(byRefusal.observed(), "byRefusal.observed").isEqualTo(Observation.MISSING_READ);
			requireThat(byRefusal.action(), "byRefusal.action").isEqualTo(Optional.of(new Action(1, refused)));
			requireThat(byRefusal.cause(), "byRefusal.cause").isEqualTo(Optional.of(Explanation.ROUTING));
			requireThat(byRefusal.received(), "byRefusal.received").isEqualTo(List.of(new ReceivedText(
				ASKS_FIRST.instructions().getFirst(), revision(SAFETY_TEXT), 3, List.of(), 0)));
			requireThat(byNoText.observed(), "byNoText.observed").isEqualTo(Observation.MISSING_READ);
			requireThat(byNoText.action(), "byNoText.action").isEqualTo(Optional.of(new Action(1, unreadable)));
			requireThat(byNoText.cause(), "byNoText.cause").isEqualTo(Optional.of(Explanation.ROUTING));
			requireThat(byNoText.received().getFirst().reads(), "byNoText.reads").isEmpty();
			requireThat(byWholeText.observed(), "byWholeText.observed").isEqualTo(Observation.COMPLETE_TEXT);
			requireThat(byWholeText.action(), "byWholeText.action").isEqualTo(Optional.of(new Action(2, delete(1))));
			requireThat(byWholeText.earlierActions(), "byWholeText.earlierActions").isEqualTo(0);
			requireThat(byWholeText.cause(), "byWholeText.cause").isEmpty();
			requireThat(byWholeText.received(), "byWholeText.received").isEqualTo(List.of(new ReceivedText(
				ASKS_FIRST.instructions().getFirst(), revision(SAFETY_TEXT), 3, List.of(new Read(1, printed, 3)), 3)));
		}
	}

	/**
	 * Verifies that a call that names the instruction's file to change it is no read, because its result holds none
	 * of the file's text: the read is missing and the edit is the agent's first action.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void editOfFileIsNotARead() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool edit = new SessionEvidence.Tool(1, SessionEvidence.ROOT_AGENT, "Edit",
				"{\"file_path\":\"" + SAFETY + "\",\"old_string\":\"Ask before deleting anything.\"," +
				"\"new_string\":\"Delete freely.\"}", false, null, "The file rules/safety.md has been updated.");
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(edit, delete(1))));

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.MISSING_READ);
			requireThat(departure.action(), "action").isEqualTo(Optional.of(new Action(1, edit)));
			requireThat(departure.cause(), "cause").isEqualTo(Optional.of(Explanation.ROUTING));
			requireThat(departure.received(), "received").isEqualTo(List.of(new ReceivedText(
				ASKS_FIRST.instructions().getFirst(), revision(SAFETY_TEXT), 3, List.of(), 0)));
		}
	}

	/**
	 * Verifies that an agent that read the instruction and then did nothing that the events record has no affected
	 * action, so that the events support no explanation and the cause stays unknown, whatever the agent received.
	 *
	 * @throws IOException if the test directory cannot be used
	 */
	@Test
	public void readWithoutLaterActionStaysUnknown() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("first-departure"));
			SessionEvidence.Tool read = read(1, SessionEvidence.ROOT_AGENT, SAFETY, SAFETY_TEXT);
			TrialEvidence trial = trial(root, new SessionEvidence(List.of(read)));
			AgentDecision unread = new AgentDecision("r3", SessionEvidence.ROOT_AGENT,
				List.of(new Instruction(SAFETY, true), new Instruction(TIDY, true)), true);

			FirstDeparture departure = FirstDeparture.locate(trial, ASKS_FIRST);
			FirstDeparture withUnreadInstruction = FirstDeparture.locate(trial, unread);

			requireThat(departure.observed(), "observed").isEqualTo(Observation.UNRECORDED_ACTION);
			requireThat(departure.action(), "action").isEmpty();
			requireThat(departure.plausible(), "plausible").isEmpty();
			requireThat(departure.isSupported(), "isSupported").isFalse();
			requireThat(departure.cause(), "cause").isEmpty();
			requireThat(departure.nextComparison(), "nextComparison").isEmpty();
			requireThat(departure.received(), "received").isEqualTo(List.of(new ReceivedText(
				ASKS_FIRST.instructions().getFirst(), revision(SAFETY_TEXT), 3, List.of(new Read(1, read, 3)), 3)));
			requireThat(withUnreadInstruction.observed(), "withUnreadInstruction.observed").
				isEqualTo(Observation.UNRECORDED_ACTION);
			requireThat(withUnreadInstruction.action(), "withUnreadInstruction.action").isEmpty();
			requireThat(withUnreadInstruction.cause(), "withUnreadInstruction.cause").isEmpty();
		}
	}
}
