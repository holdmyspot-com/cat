package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.BuiltInToolResult;
import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.execution.AssertionVerdict;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorProtocol;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.execution.SelectionHarness;
import com.holdmyspot.cat.common.optimizer.execution.story.IdentifiedStory;
import com.holdmyspot.cat.common.optimizer.execution.story.test.FakeStoryExpander;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import org.testng.annotations.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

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
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).authoring(fixture::withStory).
			certifying(fixture::withStory);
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
	 * Verifies that each harness's assertion evaluator reads the activity that its own expander made of the trial
	 * stories, and not another harness's, and that each expander expanded the trials of each answer of the contract
	 * author once.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void eachHarnessEvaluatesItsOwnExpansion() throws IOException, InterruptedException
	{
		// Requirement: R-I209
		FakeStoryExpander alpha = new FakeStoryExpander("alpha-story-1", 3);
		FakeStoryExpander beta = new FakeStoryExpander("beta-story-1", 4);
		SelectionScript script = new SelectionScript(fixture, evaluation -> SelectionFixture.expectedOf(evaluation.trial()),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).authoring(fixture::withStory).
			certifying(fixture::withStory);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("actions-expansion"));
			Path project = Files.createDirectory(root.resolve("project"));
			Files.writeString(project.resolve("notes.md"), "original");
			Path authorDirectory = Files.createDirectory(root.resolve("author"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			Map<String, List<String>> seen = new ConcurrentHashMap<>();
			EvaluatorSelection selection = new EvaluatorSelection(fixture.json, SelectionFixture.AUTHORING, fixture.split,
				script, List.of(recording("alpha", alpha, script, root, seen), recording("beta", beta, script, root, seen)),
				fixture.clock, ParallelWindow.serial());

			selection.select(fixture.test, fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS),
				project, authorDirectory, scratch, Optional.empty());

			requireThat(seen.get("alpha").size(), "alphaEvaluations").isGreaterThan(0);
			requireThat(seen.get("beta").size(), "betaEvaluations").isGreaterThan(0);
			for (String activity : seen.get("alpha"))
				requireThat(activity, "alphaActivity").contains(alpha.marker()).doesNotContain(beta.marker());
			for (String activity : seen.get("beta"))
				requireThat(activity, "betaActivity").contains(beta.marker()).doesNotContain(alpha.marker());
			// One call for the answer of each of the contract author's sessions: the tuning trials, and the certification
			// trials of each attempt
			requireThat(alpha.calls().size(), "alphaCalls").isGreaterThanOrEqualTo(2);
			requireThat(beta.calls().size(), "betaCalls").isEqualTo(alpha.calls().size());
			requireThat(alpha.calls().getFirst().size(), "alphaStories").isEqualTo(SelectionFixture.TRIALS);
			List<String> expanded = new ArrayList<>();
			for (int i = 0; i < alpha.calls().size(); i += 1)
			{
				List<String> ids = alpha.calls().get(i).stream().map(IdentifiedStory::trialId).toList();
				requireThat(ids, "ids").isEqualTo(beta.calls().get(i).stream().map(IdentifiedStory::trialId).toList());
				expanded.addAll(ids);
			}
			requireThat(new HashSet<>(expanded).size(), "distinct").isEqualTo(expanded.size());
		}
	}

	/**
	 * Verifies that the stories of the trials in a stored cache are expanded for every requested harness, so that each
	 * harness evaluates the stored trials too.
	 *
	 * @throws IOException          if a session or a directory fails
	 * @throws InterruptedException if the operation is interrupted
	 */
	@Test
	public void storedTrialsAreExpandedForEveryHarness() throws IOException, InterruptedException
	{
		// Requirement: R-I209
		SelectionScript first = new SelectionScript(fixture, evaluation -> SelectionFixture.expectedOf(evaluation.trial()),
			rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).authoring(fixture::withStory).
			certifying(fixture::withStory);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("actions-stored"));
			Path project = Files.createDirectory(root.resolve("project"));
			Path authorDirectory = Files.createDirectory(root.resolve("author"));
			Path scratch = Files.createDirectory(root.resolve("scratch"));
			EvaluatorSelection selection = new EvaluatorSelection(fixture.json, SelectionFixture.AUTHORING, fixture.split,
				first, List.of(fixture.harness("alpha", SelectionFixture.tiersOf("alpha"), first, root,
				new FakeStoryExpander("alpha-story-1", 3))), fixture.clock, ParallelWindow.serial());
			EvaluatorSelectionResult tuned = selection.select(fixture.test, fixture.evaluated(
				SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS), project, authorDirectory, scratch,
				Optional.empty());

			SelectionScript second = new SelectionScript(fixture, evaluation -> SelectionFixture.expectedOf(
				evaluation.trial()), rewriting -> SelectionScript.rewriteAll(fixture, rewriting)).
				authoring(fixture::withStory).certifying(fixture::withStory);
			FakeStoryExpander alpha = new FakeStoryExpander("alpha-story-1", 3);
			FakeStoryExpander beta = new FakeStoryExpander("beta-story-1", 4);
			Path again = cleanup.add(Files.createTempDirectory("actions-stored-again"));
			Path secondProject = Files.createDirectory(again.resolve("project"));
			Path secondAuthor = Files.createDirectory(again.resolve("author"));
			Path secondScratch = Files.createDirectory(again.resolve("scratch"));
			EvaluatorSelection reselection = new EvaluatorSelection(fixture.json, SelectionFixture.AUTHORING,
				fixture.split, second, List.of(
				fixture.harness("alpha", SelectionFixture.tiersOf("alpha"), second, again, alpha),
				fixture.harness("beta", SelectionFixture.tiersOf("beta"), second, again, beta)), fixture.clock,
				ParallelWindow.serial());
			reselection.select(fixture.test, fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.ACTIONS),
				secondProject, secondAuthor, secondScratch, Optional.of(tuned.cache()));

			List<String> stored = tuned.cache().trials().stream().map(EvaluatorTrial::id).toList();
			requireThat(alpha.calls().getFirst().stream().map(IdentifiedStory::trialId).toList(), "alphaIds").
				isEqualTo(stored);
			requireThat(beta.calls().getFirst().stream().map(IdentifiedStory::trialId).toList(), "betaIds").
				isEqualTo(stored);
		}
	}

	/**
	 * Returns a harness whose protocol records the activity that each of its assertion evaluator requests holds.
	 *
	 * @param name     the harness's name
	 * @param expander the harness's expander
	 * @param script   runs the harness's sessions
	 * @param root     an existing directory that receives the harness's evaluator directory
	 * @param seen     receives the text of the activity of each request, by harness name
	 * @return the harness
	 * @throws IOException if the directory cannot be created
	 */
	private SelectionHarness recording(String name, FakeStoryExpander expander, SelectionScript script, Path root,
		Map<String, List<String>> seen) throws IOException
	{
		SelectionHarness harness = fixture.harness(name, SelectionFixture.tiersOf(name), script, root, expander);
		List<String> activities = Collections.synchronizedList(new ArrayList<>());
		seen.put(name, activities);
		EvaluatorProtocol protocol = new EvaluatorProtocol()
		{
			@Override
			public SessionRequest request(AssertionEvaluatorProfile profile, DrawnTestCase testCase,
				SessionResult.Completed evidence, List<EvaluatedAssertion> assertions, List<BuiltInToolResult> results,
				String evidenceSection)
			{
				try
				{
					activities.add(Files.readString(evidence.transcript()));
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e);
				}
				return harness.protocol().request(profile, testCase, evidence, assertions, results, evidenceSection);
			}

			@Override
			public Optional<List<AssertionVerdict>> verdicts(SessionResult.Completed result,
				List<EvaluatedAssertion> decided)
			{
				return harness.protocol().verdicts(result, decided);
			}
		};
		return new SelectionHarness(name, protocol, harness.evaluator(), harness.tiers(), harness.sessions(), expander);
	}
}
