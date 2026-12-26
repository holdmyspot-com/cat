package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.contract.EvidenceScope;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelection;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult;
import com.holdmyspot.cat.common.optimizer.execution.ParallelWindow;
import com.holdmyspot.cat.common.optimizer.execution.RecordedSelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.RefusedSessionException;
import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheSink;
import com.holdmyspot.cat.common.optimizer.execution.WindowStoppedException;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Tests what evaluator selection does when CAT refuses an assertion evaluator's answer: it asks once more, has the
 * evaluator refusal analyst find the cause when the second answer is also refused or when refusals are frequent,
 * repairs the tuned text when the cause lies there and checks the repair before the selection resumes, and otherwise
 * stops every selection with the analysis named.
 */
public final class RefusedVerdictTest
{
	private static final Pattern VERSION = Pattern.compile("version (\\d+)");
	private static final String REPAIRED = "The answer has at most 3 sentences, version 1.";
	private static final String LOW = "model-low";
	private final SelectionFixture fixture = new SelectionFixture();

	/**
	 * What a test needs to run selection once.
	 *
	 * @param project  the staged project
	 * @param author   the contract author's directory
	 * @param scratch  the scratch directory
	 * @param journal  the directory that records the assertion evaluator's sessions
	 * @param analyses the directory that receives the analyses of refused verdicts
	 * @param root     the directory that holds the others
	 */
	private record Work(Path project, Path author, Path scratch, Path journal, Path analyses, Path root)
	{
	}

	/**
	 * A refused answer is asked once more in a session that is recorded next to the refused one, and an accepted second
	 * answer is used without an analysis.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void refusedAnswerIsAskedOnceMore() throws IOException, InterruptedException
	{
		// Requirement: R-I212
		SelectionScript script = script(evaluation ->
		{
			if (evaluation.model().equals(LOW) && evaluation.trial() == 0 && evaluation.session() == 0)
				return SelectionScript.REFUSED;
			return SelectionFixture.expectedOf(evaluation.trial());
		});
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("refused-verdict")));

			EvaluatorSelectionResult result = select(work, ParallelWindow.serial(), script);

			requireThat(result.harnesses().getFirst().reason(), "reason").isNull();
			requireThat(script.requests(SessionRole.EVALUATOR_REFUSAL_ANALYST), "analyses").isEmpty();
			List<Path> again = files(work.journal(), ".again.json");
			requireThat(again.size(), "askedAgain").isEqualTo(1);
			String name = again.getFirst().getFileName().toString();
			Path refused = again.getFirst().resolveSibling(name.substring(0, name.length() - ".again.json".length()) +
				".json");
			requireThat(Files.isRegularFile(refused), "refusedIsRecorded").isTrue();
		}
	}

	/**
	 * A second refused answer is analyzed; an analysis that finds the cause outside the tuned text stops the selection
	 * with a refusal that names the analysis file first, and the window that the selection shares stops too.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void secondRefusalIsAnalyzed() throws IOException, InterruptedException
	{
		// Requirement: R-I213
		SelectionScript script = script(evaluation ->
		{
			if (evaluation.trial() == 0 && evaluation.version() == 0)
				return SelectionScript.REFUSED;
			return SelectionFixture.expectedOf(evaluation.trial());
		});
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("refused-verdict")));
			ParallelWindow window = new ParallelWindow(1, RefusedSessionException.class::isInstance);

			RefusedSessionException e = expectThrows(RefusedSessionException.class, () -> select(work, window, script));

			Path analysis = work.analyses().resolve("refusal-analysis-claude-1.json");
			requireThat(e.getMessage(), "message").startsWith(analysis.getFileName().toString()).
				contains(analysis.toString()).contains("evaluator_prompt").
				contains("does not decide the assertion '" + SelectionFixture.ASSERTION_ID + "' exactly once").
				contains("other_id");
			JsonNode written = fixture.json.readTree(Files.readString(analysis));
			requireThat(written.path("trigger").asString(), "trigger").isEqualTo("second_refusal");
			requireThat(written.path("refusals").size(), "refusals").isEqualTo(2);
			requireThat(written.path("refusals").get(0).path("reason").asString(), "reason").isEqualTo("other_id");
			requireThat(written.path("analysis").path("cause_location").asString(), "location").
				isEqualTo("evaluator_prompt");
			List<SessionRequest> analyses = script.requests(SessionRole.EVALUATOR_REFUSAL_ANALYST);
			requireThat(analyses.size(), "analystSessions").isEqualTo(1);
			requireThat(analyses.getFirst().turns().getFirst(), "analystTurn").contains("explain_briefly").
				contains("other_id").contains(SelectionFixture.ORIGINAL_TEXT);
			requireThat(repairs(script), "repairs").isEqualTo(0);
			expectThrows(WindowStoppedException.class, () -> window.run(() -> 1));
		}
	}

	/**
	 * Five refused first answers among the ninety that one harness gave one text are analyzed, even though each second
	 * answer was accepted.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void frequentRefusalsAreAnalyzed() throws IOException, InterruptedException
	{
		// Requirement: R-I213
		SelectionScript script = script(firstAnswerRefused(List.of(0, 1, 2, 3, 4)));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("refused-verdict")));

			expectThrows(RefusedSessionException.class, () -> select(work, ParallelWindow.serial(), script));

			JsonNode written = fixture.json.readTree(Files.readString(
				work.analyses().resolve("refusal-analysis-claude-1.json")));
			requireThat(written.path("trigger").asString(), "trigger").isEqualTo("refusal_rate");
			requireThat(written.path("asked").asInt(), "asked").isEqualTo(2 * SelectionFixture.TRIALS);
			requireThat(written.path("refused").asInt(), "refused").isEqualTo(5);
			requireThat(written.path("refusals").size(), "refusals").isEqualTo(5);
			requireThat(script.requests(SessionRole.EVALUATOR_REFUSAL_ANALYST).size(), "analystSessions").isEqualTo(1);
		}
	}

	/**
	 * Four refused first answers, each accepted when asked again, are not analyzed.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void fewRefusalsAreNotAnalyzed() throws IOException, InterruptedException
	{
		// Requirement: R-I213
		SelectionScript script = script(firstAnswerRefused(List.of(0, 1, 2, 3)));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("refused-verdict")));

			EvaluatorSelectionResult result = select(work, ParallelWindow.serial(), script);

			requireThat(result.harnesses().getFirst().reason(), "reason").isNull();
			requireThat(script.requests(SessionRole.EVALUATOR_REFUSAL_ANALYST), "analyses").isEmpty();
		}
	}

	/**
	 * Five refused first answers among more than a hundred that one harness gave one text are fewer than 5% of them, and
	 * are not analyzed.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void rareRefusalsAreNotAnalyzed() throws IOException, InterruptedException
	{
		// Requirement: R-I213
		SelectionScript script = script(firstAnswerRefused(List.of(154, 155, 156, 157, 158)));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("refused-verdict")));

			EvaluatorSelectionResult result = select(work, ParallelWindow.serial(), script);

			requireThat(result.harnesses().getFirst().reason(), "reason").isNull();
			requireThat(script.requests(SessionRole.EVALUATOR_REFUSAL_ANALYST), "analyses").isEmpty();
			requireThat(files(work.journal(), ".again.json").size(), "askedAgain").isEqualTo(5);
		}
	}

	/**
	 * An analysis that finds the cause in the tuned text has the contract author repair the text, ten evaluator
	 * sessions check the repaired text before the selection resumes, and the tier is tuned again from the repaired
	 * text, which the harness's selection reads and records as a rewrite.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void tunedTextIsRepaired() throws IOException, InterruptedException
	{
		// Requirement: R-I214
		SelectionScript script = script(evaluation ->
		{
			if (evaluation.trial() == 0 && evaluation.version() == 0)
				return SelectionScript.REFUSED;
			return SelectionFixture.expectedOf(evaluation.trial());
		}).analyzing((_, _) -> analysisAt("tuned_text"));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("refused-verdict")));

			EvaluatorSelectionResult result = select(work, ParallelWindow.serial(), script);

			EvaluatorSelectionResult.HarnessSelection selection = result.harnesses().getFirst();
			requireThat(selection.reason(), "reason").isNull();
			requireThat(selection.assertionText(), "text").isEqualTo(REPAIRED);
			requireThat(selection.rewrites().stream().anyMatch(rewrite ->
				rewrite.before().equals(SelectionFixture.ORIGINAL_TEXT) && rewrite.after().equals(REPAIRED)),
				"repairIsARewrite").isTrue();
			requireThat(repairs(script), "repairs").isEqualTo(1);
			requireThat(Files.isRegularFile(work.analyses().resolve("refusal-analysis-claude-1.json")), "analysis").
				isTrue();
			JsonNode repair = fixture.json.readTree(Files.readString(
				work.analyses().resolve("refusal-analysis-claude-1-repair.json")));
			requireThat(repair.path("assertion_text").asString(), "repairFile").isEqualTo(REPAIRED);
			// Ten pre-check sessions, then the tuning trials twice each and the trials of assertion certification once
			requireThat(evaluations(script, LOW, 1), "repairedTextSessions").
				isEqualTo(10 + 2 * SelectionFixture.TRIALS + 59);
		}
	}

	/**
	 * A refusal in the check of a repaired text is analyzed again, and a second repair that the check accepts lets the
	 * selection resume.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void refusedPreCheckIsAnalyzedAgain() throws IOException, InterruptedException
	{
		// Requirement: R-I214
		SelectionScript script = script(evaluation ->
		{
			if (evaluation.trial() == 0 && evaluation.version() < 2)
				return SelectionScript.REFUSED;
			return SelectionFixture.expectedOf(evaluation.trial());
		}).analyzing((_, _) -> analysisAt("tuned_text"));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("refused-verdict")));

			EvaluatorSelectionResult result = select(work, ParallelWindow.serial(), script);

			requireThat(result.harnesses().getFirst().assertionText(), "text").
				isEqualTo("The answer has at most 3 sentences, version 2.");
			requireThat(script.requests(SessionRole.EVALUATOR_REFUSAL_ANALYST).size(), "analystSessions").isEqualTo(2);
			requireThat(repairs(script), "repairs").isEqualTo(2);
			JsonNode second = fixture.json.readTree(Files.readString(
				work.analyses().resolve("refusal-analysis-claude-2.json")));
			requireThat(second.path("trigger").asString(), "trigger").isEqualTo("pre_check");
		}
	}

	/**
	 * An entry is repaired at most twice: a refusal in the check of the second repair is analyzed, and the selection
	 * stops with a refusal that names that analysis.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void repairsAreCapped() throws IOException, InterruptedException
	{
		// Requirement: R-I214
		SelectionScript script = script(evaluation ->
		{
			if (evaluation.trial() == 0)
				return SelectionScript.REFUSED;
			return SelectionFixture.expectedOf(evaluation.trial());
		}).analyzing((_, _) -> analysisAt("tuned_text"));
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("refused-verdict")));

			RefusedSessionException e = expectThrows(RefusedSessionException.class,
				() -> select(work, ParallelWindow.serial(), script));

			requireThat(e.getMessage(), "message").startsWith("refusal-analysis-claude-3.json").contains("tuned_text");
			requireThat(script.requests(SessionRole.EVALUATOR_REFUSAL_ANALYST).size(), "analystSessions").isEqualTo(3);
			requireThat(repairs(script), "repairs").isEqualTo(2);
			JsonNode third = fixture.json.readTree(Files.readString(
				work.analyses().resolve("refusal-analysis-claude-3.json")));
			requireThat(third.path("outcome").asString(), "outcome").isEqualTo("repair_limit_reached");
		}
	}

	/**
	 * A refused answer on an altered text of the wording sensitivity check is analyzed, and the selection stops even
	 * when the analysis finds the cause in the text, because CAT repairs only the tuned text.
	 *
	 * @throws IOException          if a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	@Test
	public void refusedAlteredTextStops() throws IOException, InterruptedException
	{
		// Requirement: R-I214
		SelectionScript script = script(evaluation -> SelectionFixture.expectedOf(evaluation.trial())).
			analyzing((_, _) -> analysisAt("tuned_text")).
			altering(evaluation ->
			{
				if (evaluation.trial() == 0 && evaluation.condition() == 1)
					return SelectionScript.REFUSED;
				return SelectionFixture.opposite(SelectionFixture.expectedOf(evaluation.trial()));
			});
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Work work = work(cleanup.add(Files.createTempDirectory("refused-verdict")));

			RefusedSessionException e = expectThrows(RefusedSessionException.class,
				() -> select(work, ParallelWindow.serial(), script));

			requireThat(e.getMessage(), "message").startsWith("refusal-analysis-claude-1.json");
			requireThat(repairs(script), "repairs").isEqualTo(0);
			JsonNode written = fixture.json.readTree(Files.readString(
				work.analyses().resolve("refusal-analysis-claude-1.json")));
			requireThat(written.path("outcome").asString(), "outcome").isEqualTo("altered_text_refused");
		}
	}

	/**
	 * Returns an evaluator that refuses the first answer for each of some trials under the text that the user wrote in
	 * the cheapest tier, and accepts every other answer.
	 *
	 * @param trials the numbers of the trials
	 * @return the evaluator
	 */
	private static SelectionScript.Evaluator firstAnswerRefused(List<Integer> trials)
	{
		return evaluation ->
		{
			if (evaluation.model().equals(LOW) && evaluation.version() == 0 && evaluation.session() == 0 &&
				trials.contains(evaluation.trial()))
			{
				return SelectionScript.REFUSED;
			}
			return SelectionFixture.expectedOf(evaluation.trial());
		};
	}

	/**
	 * Returns the analyst's final message that finds the cause at a place.
	 *
	 * @param location the place
	 * @return the message
	 */
	private String analysisAt(String location)
	{
		return fixture.json.writeValueAsString(fixture.json.createObjectNode().
			put("cause_location", location).
			put("cause", "The text invites the evaluator to name the requirement.").
			put("evidence", "The refused answer's item has the id 'explain_briefly'.").
			put("candidate_text", "The answer has at most 3 sentences."));
	}

	/**
	 * Returns the number of assertion repair sessions that a script ran.
	 *
	 * @param script the script
	 * @return the number
	 */
	private static int repairs(SelectionScript script)
	{
		return (int) script.requests(SessionRole.ASSERTION_REWRITER).stream().filter(request ->
			request.turns().getFirst().contains("### Refusal analysis")).count();
	}

	/**
	 * Returns the number of assertion evaluator sessions of a model on one version of the text.
	 *
	 * @param script  the script
	 * @param model   the model
	 * @param version the version
	 * @return the number
	 */
	private static int evaluations(SelectionScript script, String model, int version)
	{
		int count = 0;
		for (SessionRequest request : script.requests(SessionRole.EVALUATOR))
		{
			Matcher matcher = VERSION.matcher(request.turns().getFirst());
			int found = 0;
			if (matcher.find())
				found = Integer.parseInt(matcher.group(1));
			if (request.profile().model().equals(model) && found == version)
				++count;
		}
		return count;
	}

	/**
	 * Returns the files of a directory tree whose names end with a suffix.
	 *
	 * @param directory the directory
	 * @param suffix    the suffix
	 * @return the files
	 * @throws IOException if the directory cannot be read
	 */
	private static List<Path> files(Path directory, String suffix) throws IOException
	{
		if (!Files.isDirectory(directory))
			return List.of();
		try (Stream<Path> paths = Files.walk(directory))
		{
			return paths.filter(path -> path.getFileName().toString().endsWith(suffix)).sorted().toList();
		}
	}

	/**
	 * Returns a script whose assertion evaluator decides as an evaluator does and whose rewrites rewrite the text for
	 * each disagreement.
	 *
	 * @param evaluator decides each verdict
	 * @return the script
	 */
	private SelectionScript script(SelectionScript.Evaluator evaluator)
	{
		return new SelectionScript(fixture, evaluator, rewriting -> SelectionScript.rewriteAll(fixture, rewriting));
	}

	/**
	 * Creates the staged project and the directories of one selection.
	 *
	 * @param root an existing directory
	 * @return the directories
	 * @throws IOException if a directory cannot be created
	 */
	private static Work work(Path root) throws IOException
	{
		Path project = Files.createDirectory(root.resolve("project"));
		Files.writeString(project.resolve("notes.md"), "original");
		Path author = Files.createDirectory(root.resolve("author"));
		Path scratch = Files.createDirectory(root.resolve("scratch"));
		return new Work(project, author, scratch, root.resolve("journal"), root.resolve("analyses"), root);
	}

	/**
	 * Runs selection of the fixture's assertion with one harness, whose assertion evaluator sessions are recorded.
	 *
	 * @param work   the directories
	 * @param window the window
	 * @param script runs every session
	 * @return the result
	 * @throws IOException          if a session does not complete or a directory fails
	 * @throws InterruptedException if the test is interrupted
	 */
	private EvaluatorSelectionResult select(Work work, ParallelWindow window, SelectionScript script)
		throws IOException, InterruptedException
	{
		SelectionSessions evaluators = new RecordedSelectionSessions(fixture.json, Yielding.fileReplacer(),
			work.journal(), script);
		EvaluatorSelection selection = new EvaluatorSelection(fixture.json, SelectionFixture.AUTHORING, fixture.split,
			script, List.of(fixture.harness("claude", fixture.tiers, evaluators, work.root())), fixture.clock, window);
		return selection.select(fixture.test, fixture.evaluated(SelectionFixture.ORIGINAL_TEXT, EvidenceScope.RESPONSE),
			work.project(), work.author(), work.scratch(), Optional.empty(), TunedAssertionCacheSink.discarding(),
			work.analyses(), work.analyses());
	}
}
