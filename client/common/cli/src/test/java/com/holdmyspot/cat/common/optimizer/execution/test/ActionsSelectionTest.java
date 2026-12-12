package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Tests that evaluator selection shows an assertion evaluator the project that an actions assertion's evaluator trial
 * changed.
 */
public final class ActionsSelectionTest
{
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * Creates the test.
	 */
	public ActionsSelectionTest()
	{
	}

	/**
	 * Verifies that the assertion evaluator reads a project in which an evaluator trial's changed file has its new
	 * content, its deleted file is absent and the rest of the staged project is unchanged, and that the staged project
	 * itself is not changed.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void evaluatorReadsTheTrialsChangedProject() throws IOException, InterruptedException
	{
		// Requirement: R-L26
		SelectionScript script = new SelectionScript(fixture,
			evaluation -> SelectionFixture.expectedOf(evaluation.trial()),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).authoring(this::withActivity).
			certifying(this::withActivity);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("actions-selection"));
			Path project = Files.createDirectory(root.resolve("project"));
			Files.writeString(project.resolve("notes.md"), "original");
			Files.writeString(project.resolve("old.md"), "to delete");
			Files.writeString(project.resolve("kept.md"), "kept");
			Path authorDirectory = Files.createDirectory(root.resolve("author"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			EvaluatorSelection selection = new EvaluatorSelection(fixture.json, SelectionFixture.AUTHORING, fixture.split,
				script, List.of(fixture.harness("claude", fixture.tiers, script, root)), fixture.clock,
				ParallelWindow.serial());
			EvaluatorSelectionResult result = selection.select(fixture.test, fixture.evaluated(
				SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS), project, authorDirectory, scratch,
				Optional.empty());

			requireThat(result.harnesses().getFirst().evaluator().model(), "evaluator").isEqualTo("model-low");
			List<SessionRequest> evaluations = script.requests(SessionRole.EVALUATOR);
			requireThat(evaluations.size(), "evaluations").isEqualTo(2 * SelectionFixture.TRIALS + 59);
			for (SessionRequest request : evaluations)
			{
				Path effects = request.readOnly().getFirst();
				requireThat(Files.readString(effects.resolve("notes.md")), "notes").isEqualTo("changed");
				requireThat(Files.exists(effects.resolve("old.md")), "deletedExists").isFalse();
				requireThat(Files.readString(effects.resolve("kept.md")), "kept").isEqualTo("kept");
			}
			requireThat(Files.readString(project.resolve("notes.md")), "stagedNotes").isEqualTo("original");
			requireThat(Files.exists(project.resolve("old.md")), "stagedOld").isTrue();
		}
	}

	/**
	 * Gives each trial an activity of the main agent, a changed file and a deleted file.
	 *
	 * @param output the output
	 * @return the output
	 */
	private ObjectNode withActivity(ObjectNode output)
	{
		for (JsonNode node : output.get("trials"))
		{
			ObjectNode trial = (ObjectNode) node;
			ObjectNode activity = fixture.json.createObjectNode().put("format_version", 1);
			activity.putArray("entries").addObject().put("type", "tool").putObject("entry").put("turn", 1).
				put("agent", "root").put("tool", "Read").put("input", "notes.md").put("command", false).
				putNull("exit_status").put("output", "text").putArray("running");
			activity.putArray("received").add("text");
			trial.set("trial_activity", activity);
			ArrayNode changes = trial.putArray("project_changes");
			changes.addObject().put("path", "notes.md").put("content", "changed");
			changes.addObject().put("path", "old.md").putNull("content");
		}
		return output;
	}
}
