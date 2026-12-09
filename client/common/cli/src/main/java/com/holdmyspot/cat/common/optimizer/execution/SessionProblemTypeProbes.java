package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.prompt.TrialFailureClassifierPrompt;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Asks the problem type cases of a problem type in the prompt of the role that decides the problem type, so that a
 * session answers a case as the role's own session answers the same material.
 * <p>
 * A trial failure classifier case names the trial's effects directory and transcript, but a problem type case has no
 * trial, so the session is given an empty effects directory and an empty transcript.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the lint and the classifier prompt are.
 */
public final class SessionProblemTypeProbes implements ProblemTypeProbes
{
	private final AssertionLint lint;
	private final TrialFailureClassifierPrompt classifier;
	private final Path work;

	/**
	 * Creates the probes.
	 *
	 * @param lint       builds the assertion linter's requests and reads its answers
	 * @param classifier builds the trial failure classifier's requests and reads its answers
	 * @param work       the directory that holds the directory of each problem type, which is created if it is missing
	 * @throws NullPointerException if any argument is null
	 */
	public SessionProblemTypeProbes(AssertionLint lint, TrialFailureClassifierPrompt classifier, Path work)
	{
		requireThat(lint, "lint").isNotNull();
		requireThat(classifier, "classifier").isNotNull();
		requireThat(work, "work").isNotNull();
		this.lint = lint;
		this.classifier = classifier;
		this.work = work;
	}

	@Override
	public ProblemTypeProbe of(TierProblemType problemType) throws IOException
	{
		requireThat(problemType, "problemType").isNotNull();
		Path directory = work.resolve(problemType.label());
		Files.createDirectories(directory);
		if (problemType.role() == RoleAgent.ASSERTION_LINTER)
			return new LintProbe(problemType, directory);
		Path effects = directory.resolve("effects");
		Files.createDirectories(effects);
		Path transcript = directory.resolve("transcript").resolve("transcript.jsonl");
		Files.createDirectories(transcript.getParent());
		if (!Files.exists(transcript))
			Files.createFile(transcript);
		return new ClassifierProbe(directory.resolve("session"), transcript, effects);
	}

	/**
	 * Asks the assertion linter's problem type cases.
	 */
	private final class LintProbe implements ProblemTypeProbe
	{
		private final TierProblemType problemType;
		private final Path directory;

		/**
		 * Creates a probe.
		 *
		 * @param problemType      the problem type
		 * @param directory the directory that the sessions work in
		 */
		private LintProbe(TierProblemType problemType, Path directory)
		{
			this.problemType = problemType;
			this.directory = directory;
		}

		@Override
		public SessionRequest request(TrialProfile profile, ProblemTypeCase problemTypeCase) throws IOException
		{
			requireThat(profile, "profile").isNotNull();
			requireThat(problemTypeCase, "problemTypeCase").isNotNull();
			return lint.problemTypeCaseRequest(directory, profile, problemTypeCase);
		}

		@Override
		public String answer(SessionResult.Completed result)
		{
			return lint.problemTypeAnswer(result, problemType);
		}
	}

	/**
	 * Asks the trial failure classifier's problem type cases.
	 */
	private final class ClassifierProbe implements ProblemTypeProbe
	{
		private final Path directory;
		private final Path transcript;
		private final Path effects;

		/**
		 * Creates a probe.
		 *
		 * @param directory  the directory that the sessions work in, which is created if it is missing
		 * @param transcript the empty transcript
		 * @param effects    the empty effects directory
		 */
		private ClassifierProbe(Path directory, Path transcript, Path effects)
		{
			this.directory = directory;
			this.transcript = transcript;
			this.effects = effects;
		}

		@Override
		public SessionRequest request(TrialProfile profile, ProblemTypeCase problemTypeCase) throws IOException
		{
			requireThat(profile, "profile").isNotNull();
			requireThat(problemTypeCase, "problemTypeCase").isNotNull();
			Files.createDirectories(directory);
			return classifier.problemTypeCaseRequest(directory, profile, problemTypeCase, transcript, effects);
		}

		@Override
		public String answer(SessionResult.Completed result)
		{
			return classifier.problemTypeAnswer(result);
		}
	}
}
