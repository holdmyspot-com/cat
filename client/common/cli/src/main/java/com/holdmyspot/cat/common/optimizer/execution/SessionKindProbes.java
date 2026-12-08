package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.KindCase;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierKind;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.prompt.TrialFailureClassifierPrompt;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Asks the kind cases of a kind in the prompt of the role that decides the kind, so that a session answers a case as
 * the role's own session answers the same material.
 * <p>
 * A trial failure classifier case names the trial's effects directory and transcript, but a kind case has no trial, so
 * the session is given an empty effects directory and an empty transcript.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the lint and the classifier prompt are.
 */
public final class SessionKindProbes implements KindProbes
{
	private final AssertionLint lint;
	private final TrialFailureClassifierPrompt classifier;
	private final Path work;

	/**
	 * Creates the probes.
	 *
	 * @param lint       builds the assertion linter's requests and reads its answers
	 * @param classifier builds the trial failure classifier's requests and reads its answers
	 * @param work       the directory that holds the directory of each kind, which is created if it is missing
	 * @throws NullPointerException if any argument is null
	 */
	public SessionKindProbes(AssertionLint lint, TrialFailureClassifierPrompt classifier, Path work)
	{
		requireThat(lint, "lint").isNotNull();
		requireThat(classifier, "classifier").isNotNull();
		requireThat(work, "work").isNotNull();
		this.lint = lint;
		this.classifier = classifier;
		this.work = work;
	}

	@Override
	public KindProbe of(TierKind kind) throws IOException
	{
		requireThat(kind, "kind").isNotNull();
		Path directory = work.resolve(kind.label());
		Files.createDirectories(directory);
		if (kind.role() == RoleAgent.ASSERTION_LINTER)
			return new LintProbe(kind, directory);
		Path effects = directory.resolve("effects");
		Files.createDirectories(effects);
		Path transcript = directory.resolve("transcript").resolve("transcript.jsonl");
		Files.createDirectories(transcript.getParent());
		if (!Files.exists(transcript))
			Files.createFile(transcript);
		return new ClassifierProbe(directory.resolve("session"), transcript, effects);
	}

	/**
	 * Asks the assertion linter's kind cases.
	 */
	private final class LintProbe implements KindProbe
	{
		private final TierKind kind;
		private final Path directory;

		/**
		 * Creates a probe.
		 *
		 * @param kind      the kind
		 * @param directory the directory that the sessions work in
		 */
		private LintProbe(TierKind kind, Path directory)
		{
			this.kind = kind;
			this.directory = directory;
		}

		@Override
		public SessionRequest request(TrialProfile profile, KindCase kindCase) throws IOException
		{
			requireThat(profile, "profile").isNotNull();
			requireThat(kindCase, "kindCase").isNotNull();
			return lint.kindCaseRequest(directory, profile, kindCase);
		}

		@Override
		public String answer(SessionResult.Completed result)
		{
			return lint.kindAnswer(result, kind);
		}
	}

	/**
	 * Asks the trial failure classifier's kind cases.
	 */
	private final class ClassifierProbe implements KindProbe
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
		public SessionRequest request(TrialProfile profile, KindCase kindCase) throws IOException
		{
			requireThat(profile, "profile").isNotNull();
			requireThat(kindCase, "kindCase").isNotNull();
			Files.createDirectories(directory);
			return classifier.kindCaseRequest(directory, profile, kindCase, transcript, effects);
		}

		@Override
		public String answer(SessionResult.Completed result)
		{
			return classifier.kindAnswer(result);
		}
	}
}
