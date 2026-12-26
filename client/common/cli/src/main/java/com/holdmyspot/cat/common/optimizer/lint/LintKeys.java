package com.holdmyspot.cat.common.optimizer.lint;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.DrawnTestCase;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorProfile;
import com.holdmyspot.cat.common.optimizer.contract.EvaluatedAssertion;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TestCase;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceFile;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Decides which parts of an earlier lint trial a later lint of its test reuses.
 * <p>
 * A trial's <b>reuse key</b> covers everything that its session receives: its source, cell, turns, test case values,
 * workspace files, trial plugins, time limit and the measurement identity. A trial whose key is unchanged starts no
 * session, and its stored record is decided again. Assertions, built-in tools, examples, the rubric and the evaluator
 * are not part of it, because they decide a record and do not shape it.
 * <p>
 * An evaluated assertion's <b>evaluating digest</b> covers everything that its evaluator receives besides the trial's
 * record: the evaluator, the test case and the assertion. A verdict whose digest is unchanged on a reused record is
 * kept; the evaluator decides the assertion again only when its statement, evidence scope, rubric, decision rule,
 * own rubric, own decision rule or evaluator changed.
 */
public final class LintKeys
{
	private static final String REUSE_FORMAT = "cat-lint-reuse-key-v1";
	private static final String EVALUATING_FORMAT = "cat-lint-evaluating-v1";

	/**
	 * Prevents instantiation.
	 */
	private LintKeys()
	{
	}

	/**
	 * Returns the reuse key of a lint trial.
	 *
	 * @param source      the identity of the source that the trial's project is copied from: its files, the files of
	 *                    it that the project holds and the paths that the project leaves out
	 * @param role        what the trial runs on
	 * @param cellId      the trial's cell
	 * @param profile     the cell's trial profile
	 * @param turns       the trial's turns, with the test case's values filled in
	 * @param testCase    the trial's test case
	 * @param workspace   the files that the trial's workspace receives for the test case
	 * @param plugins     the identity of the trial plugins that the trial installs, and of what a control trial removes
	 *                    from them
	 * @param timeLimit   the time that the trial's session may take
	 * @param measurement the identity of the conditions that the trial's session runs in, such as the harness and its
	 *                    session environment version
	 * @return the key
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Sha256 reuseKey(Sha256 source, LintRole role, String cellId, TrialProfile profile, List<String> turns,
		TestCase testCase, TestWorkspace workspace, String plugins, Duration timeLimit, String measurement)
	{
		requireThat(source, "source").isNotNull();
		requireThat(role, "role").isNotNull();
		requireThat(cellId, "cellId").isNotNull();
		requireThat(profile, "profile").isNotNull();
		requireThat(turns, "turns").isNotNull();
		requireThat(testCase, "testCase").isNotNull();
		requireThat(workspace, "workspace").isNotNull();
		requireThat(plugins, "plugins").isNotNull();
		requireThat(timeLimit, "timeLimit").isNotNull();
		requireThat(measurement, "measurement").isNotNull();
		DigestEncoder encoder = new DigestEncoder().text(REUSE_FORMAT).digest(source).
			text(role.name().toLowerCase(Locale.ROOT)).text(cellId).text(profile.model()).text(profile.effort()).
			number(profile.toolOutputTokenLimit()).count(turns.size());
		for (String turn : turns)
			encoder.text(turn);
		encoder.values(testCase.values());
		Map<String, WorkspaceFile> files = new TreeMap<>(workspace.files());
		encoder.count(files.size());
		for (Map.Entry<String, WorkspaceFile> file : files.entrySet())
			encode(encoder, file.getKey(), file.getValue());
		// A workspace file can name the expected outcome, so it shapes what the session receives only through them
		encoder.text(workspace.expectedOutcome()).text(plugins).number(timeLimit.toMillis()).text(measurement);
		// A trial without a stub directory keeps the key that it had before the property existed
		if (workspace.stubDirectory().isPresent())
			encoder.text("stub_directory").text(workspace.stubDirectory().get());
		return encoder.digest();
	}

	/**
	 * Adds a workspace file to a digest: its path, its kind and its content, a file that is not text by the SHA-256 of
	 * its bytes.
	 *
	 * @param encoder the digest
	 * @param path    the file's path in the workspace
	 * @param file    the file
	 */
	static void encode(DigestEncoder encoder, String path, WorkspaceFile file)
	{
		String kind = "file";
		if (file.link())
			kind = "link";
		else if (file.binary())
			kind = "binary";
		// Any other file keeps the digest that it had before a file could be executable
		if (file.executable())
			kind = "executable " + kind;
		encoder.text(path).text(kind);
		if (file.binary())
			encoder.digest(Sha256.of(file.bytes()));
		else
			encoder.text(file.content());
	}

	/**
	 * Returns the evaluating digest of an evaluated assertion of a lint trial.
	 *
	 * @param evaluatorVersion the version of the harness's evaluator
	 * @param evaluator        the evaluator that decides the assertion
	 * @param testCase     the trial's test case
	 * @param assertion    the assertion
	 * @return the digest
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if the evaluator has no prompt for the assertion's evidence scope
	 */
	public static Sha256 evaluating(int evaluatorVersion, AssertionEvaluatorProfile evaluator, DrawnTestCase testCase,
		EvaluatedAssertion assertion)
	{
		requireThat(evaluator, "evaluator").isNotNull();
		requireThat(testCase, "testCase").isNotNull();
		requireThat(assertion, "assertion").isNotNull();
		TrialProfile profile = evaluator.profile();
		DigestEncoder encoder = new DigestEncoder().text(EVALUATING_FORMAT).text(profile.model()).text(profile.effort()).
			number(evaluatorVersion);
		for (String text : List.of(evaluator.prompt(assertion.scope()), evaluator.rubric(), evaluator.decisionRule(),
			evaluator.resultSchema()))
		{
			encoder.text(text);
		}
		TestCase values = testCase.testCase();
		encoder.text(testCase.testId()).values(values.values()).text(values.expectedOutcome()).
			count(testCase.turns().size());
		for (String turn : testCase.turns())
			encoder.text(turn);
		encoder.text(testCase.expectedBehaviour());
		Requirement requirement = assertion.requirement();
		encoder.text(assertion.assertion().id()).text(assertion.assertion().statement(PromptTest.textByName(values))).
			text(assertion.scope().name().toLowerCase(Locale.ROOT)).
			text(Objects.requireNonNullElse(assertion.assertion().rubric(), "")).
			text(Objects.requireNonNullElse(assertion.assertion().decisionRule(), "")).
			text(requirement.id()).text(requirement.description()).text(requirement.source());
		List<String> behaviors = assertion.behaviors();
		encoder.count(behaviors.size());
		for (String behavior : behaviors)
			encoder.text(behavior);
		return encoder.digest();
	}
}
