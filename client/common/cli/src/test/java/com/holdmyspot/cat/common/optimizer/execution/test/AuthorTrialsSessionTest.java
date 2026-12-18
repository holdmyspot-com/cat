package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsJob;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrialsProtocol;
import com.holdmyspot.cat.common.optimizer.measurement.test.AuthorSessionRow;
import com.holdmyspot.cat.common.optimizer.measurement.test.AuthorTrialsSession;
import com.holdmyspot.cat.common.optimizer.measurement.test.ReplaySessionPort;
import com.holdmyspot.cat.common.optimizer.measurement.test.RunContext;
import com.holdmyspot.cat.common.optimizer.measurement.test.SessionOutcome;
import com.holdmyspot.cat.common.optimizer.measurement.test.TrialFormat;
import com.holdmyspot.cat.common.optimizer.port.ExtraPermissionSessions;
import com.holdmyspot.cat.common.optimizer.port.ExtraPermissions;
import com.holdmyspot.cat.common.optimizer.port.RateLimitWindow;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests {@link AuthorTrialsSession}, which runs one evaluator trials author session the way that selection does and
 * measures it.
 */
public final class AuthorTrialsSessionTest
{
	private static final TokenUsage USAGE = new TokenUsage(35_861, 13_652, 72_017, 14_709);
	private static final List<RateLimitWindow> WINDOWS = List.of(new RateLimitWindow(0.4,
		Instant.parse("2026-12-17T15:00:00Z")));
	private final SelectionFixture fixture = new SelectionFixture();
	private final EvaluatorTrialsProtocol protocol = new EvaluatorTrialsProtocol(fixture.json);
	private final RunContext context = new RunContext("claude", TrialFormat.STORY, 1, "abc123", "replay", 1, false);

	/**
	 * Creates the test.
	 */
	public AuthorTrialsSessionTest()
	{
	}

	/**
	 * Returns the request that selection sends the author for the fixture's assertion.
	 *
	 * @return the request
	 */
	private SessionRequest request()
	{
		return protocol.request(Path.of("author"), SelectionFixture.AUTHORING, EvaluatorTrialsJob.TUNING,
			fixture.evaluated(), fixture.test, fixture.developmentCases());
	}

	/**
	 * Returns a valid answer of 45 tuning trials.
	 *
	 * @return the answer
	 */
	private String valid()
	{
		return fixture.json.writeValueAsString(fixture.trials(45, fixture.developmentCases().size()));
	}

	/**
	 * Returns the port that the driver uses: a replaying port under the contract author's agent.
	 *
	 * @param replay the replaying port
	 * @return the port
	 */
	private static SessionPort author(ReplaySessionPort replay)
	{
		FakeRoleAgents agents = new FakeRoleAgents().define(new RoleAgentResolution("contract-author", "sonnet",
			"high"));
		return new ExtraPermissionSessions(replay, ExtraPermissions.NONE, agents);
	}

	/**
	 * Returns a script that answers with some answers.
	 *
	 * @param answers the answers, one for each turn
	 * @return the script
	 */
	private static ReplaySessionPort.Script script(List<String> answers)
	{
		return new ReplaySessionPort.Script(answers, Optional.of(USAGE), "claude-sonnet-5-5", WINDOWS,
			Optional.empty());
	}

	/**
	 * Returns the hexadecimal SHA-256 digest of a text.
	 *
	 * @param text the text
	 * @return the digest
	 * @throws NoSuchAlgorithmException if the platform lacks SHA-256
	 */
	private static String sha256(String text) throws NoSuchAlgorithmException
	{
		MessageDigest digest = MessageDigest.getInstance("SHA-256");
		return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
	}

	/**
	 * Verifies that a valid first answer is accepted without a correction turn, under the contract author's profile,
	 * and that every field of the row is filled.
	 *
	 * @throws IOException              if the session fails
	 * @throws InterruptedException     if the thread is interrupted
	 * @throws NoSuchAlgorithmException if the platform lacks SHA-256
	 */
	@Test
	public void validAnswerIsAccepted() throws IOException, InterruptedException, NoSuchAlgorithmException
	{
		// Requirement: R-I217
		String answer = valid();
		ReplaySessionPort replay = new ReplaySessionPort(List.of(script(List.of(answer))));
		SessionRequest request = request();
		AuthorSessionRow row = new AuthorTrialsSession(fixture.json).run(author(replay), request, context);

		requireThat(row.measure().outcome(), "outcome").isEqualTo(SessionOutcome.ACCEPTED);
		requireThat(row.measure().correctionTurn(), "correctionTurn").isFalse();
		requireThat(row.measure().trialCount(), "trialCount").isEqualTo(45);
		requireThat(row.measure().answerBytes(), "answerBytes").
			isEqualTo((long) answer.getBytes(StandardCharsets.UTF_8).length);
		requireThat(row.measure().usage(), "usage").isEqualTo(Optional.of(USAGE));
		requireThat(row.measure().windows(), "windows").isEqualTo(WINDOWS);
		requireThat(row.setup().requested(), "requested").isEqualTo(SelectionFixture.AUTHORING);
		requireThat(row.setup().effective(), "effective").isEqualTo(new TrialProfile("sonnet", "high"));
		requireThat(row.setup().agent(), "agent").isEqualTo("contract-author");
		requireThat(row.setup().promptSha256(), "promptSha256").isEqualTo(sha256(request.turns().getFirst()));
		requireThat(replay.sessions().getFirst().request().profile(), "started").
			isEqualTo(new TrialProfile("sonnet", "high"));
		requireThat(row.missingFields(), "missingFields").isEmpty();
	}

	/**
	 * Verifies that an answer that CAT refuses, followed by a valid correction, is accepted with a correction turn.
	 *
	 * @throws IOException          if the session fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void correctedAnswerCountsTheTurn() throws IOException, InterruptedException
	{
		// Requirement: R-I217
		ReplaySessionPort replay = new ReplaySessionPort(List.of(script(List.of("{}", valid()))));
		AuthorSessionRow row = new AuthorTrialsSession(fixture.json).run(author(replay), request(), context);

		requireThat(row.measure().outcome(), "outcome").isEqualTo(SessionOutcome.ACCEPTED);
		requireThat(row.measure().correctionTurn(), "correctionTurn").isTrue();
		requireThat(row.measure().trialCount(), "trialCount").isEqualTo(45);
	}

	/**
	 * Verifies that an answer that CAT refuses after its correction turn is reported as refused with the refusal.
	 *
	 * @throws IOException          if the session fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void refusedCorrectionIsReported() throws IOException, InterruptedException
	{
		// Requirement: R-I217
		ReplaySessionPort replay = new ReplaySessionPort(List.of(script(List.of("{}", "{}"))));
		AuthorSessionRow row = new AuthorTrialsSession(fixture.json).run(author(replay), request(), context);

		requireThat(row.measure().outcome(), "outcome").isEqualTo(SessionOutcome.REFUSED);
		requireThat(row.measure().correctionTurn(), "correctionTurn").isTrue();
		requireThat(row.measure().refusal(), "refusal").isNotBlank();
		requireThat(row.missingFields(), "missingFields").isEmpty();
	}

	/**
	 * Verifies that a session that does not complete is reported with its reason.
	 *
	 * @throws IOException          if the session fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Test
	public void failedSessionIsReported() throws IOException, InterruptedException
	{
		// Requirement: R-I217
		ReplaySessionPort replay = new ReplaySessionPort(List.of(ReplaySessionPort.Script.failing("runner exited")));
		AuthorSessionRow row = new AuthorTrialsSession(fixture.json).run(author(replay), request(), context);

		requireThat(row.measure().outcome(), "outcome").isEqualTo(SessionOutcome.NOT_COMPLETED);
		requireThat(row.measure().refusal(), "refusal").contains("runner exited");
		requireThat(row.measure().correctionTurn(), "correctionTurn").isFalse();
	}
}
