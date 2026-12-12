package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.execution.ProblemTypeCasesProtocol;
import com.holdmyspot.cat.common.optimizer.execution.SessionProblemTypeCaseAuthor;
import com.holdmyspot.cat.common.optimizer.execution.TierSessions;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.testng.annotations.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the contract author's jobs that write and replace problem type cases: a refused response gets one correction
 * turn in the same session, and a valid response gets none.
 */
public final class SessionProblemTypeCaseAuthorTest
{
	private static final TierProblemType PROBLEM_TYPE = TierProblemType.DEGREE_WORD_WITHOUT_MEASURABLE_CONDITION;
	private static final String ASSERTIONS = "[{\"id\":\"short_answer\",\"statement\":\"The reply is short.\"," +
		"\"tool\":null,\"on_tool_failure\":\"evaluator\",\"requirement_id\":\"explain\",\"evidence_scope\":\"response\"," +
		"\"evaluator_reason\":\"Brevity needs meaning.\",\"requirement\":{\"description\":\"Explain.\"," +
		"\"trigger\":\"always\"}}]";

	/**
	 * Creates the test.
	 */
	public SessionProblemTypeCaseAuthorTest()
	{
	}

	/**
	 * A refused first response is corrected in the same session: the author receives the refusal text, and the cases of
	 * its corrected response are the result.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the job is interrupted
	 */
	@Test
	public void refusedWriteIsCorrectedOnce() throws IOException, InterruptedException
	{
		// Requirement: R-E30
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			ScriptedAuthorSession session = new ScriptedAuthorSession("not json", valid(6).toString());
			SessionProblemTypeCaseAuthor author = author(cleanup, session);

			ProblemTypeCases cases = author.write(PROBLEM_TYPE);

			requireThat(cases.cases().size(), "cases").isEqualTo(6);
			requireThat(session.sessions, "sessions").isEqualTo(1);
			requireThat(session.turns.size(), "turns").isEqualTo(2);
			requireThat(session.turns.getLast(), "correction").
				contains("The final response of the problem type cases session is not one JSON object").
				doesNotContain("{{");
		}
	}

	/**
	 * A response that is refused twice fails the job with the notice of the second refusal, and the author gets no
	 * second correction.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the job is interrupted
	 */
	@Test
	public void secondRefusalFailsTheWrite() throws IOException, InterruptedException
	{
		// Requirement: R-E30
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			ScriptedAuthorSession session = new ScriptedAuthorSession("not json", valid(5).toString());
			SessionProblemTypeCaseAuthor author = author(cleanup, session);

			try
			{
				author.write(PROBLEM_TYPE);
				throw new AssertionError("Expected the second refusal to fail the job");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("do not satisfy the result schema");
			}
			requireThat(session.turns.size(), "turns").isEqualTo(2);
		}
	}

	/**
	 * A valid first response is read as it was before the correction turn existed: the session sends no second turn.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the job is interrupted
	 */
	@Test
	public void validWriteGetsNoCorrection() throws IOException, InterruptedException
	{
		// Requirement: R-E30
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			ScriptedAuthorSession session = new ScriptedAuthorSession(valid(6).toString());
			SessionProblemTypeCaseAuthor author = author(cleanup, session);

			ProblemTypeCases cases = author.write(PROBLEM_TYPE);

			requireThat(cases.cases().size(), "cases").isEqualTo(6);
			requireThat(session.turns.size(), "turns").isEqualTo(1);
		}
	}

	/**
	 * A refused replacement is corrected once in the same session, and a replacement that is refused twice fails the
	 * job.
	 *
	 * @throws IOException          if the test directory cannot be used
	 * @throws InterruptedException if the job is interrupted
	 */
	@Test
	public void refusedReplacementIsCorrectedOnce() throws IOException, InterruptedException
	{
		// Requirement: R-E30
		List<ProblemTypeCase> voided = List.of(TierRig.cases(PROBLEM_TYPE, 6, "").cases().getFirst());
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			ScriptedAuthorSession corrected = new ScriptedAuthorSession("{\"cases\":[]}", replacement(voided).toString());
			List<ProblemTypeCase> replacements = author(cleanup, corrected).replace(PROBLEM_TYPE, voided);

			requireThat(replacements.stream().map(ProblemTypeCase::id).toList(), "ids").isEqualTo(List.of("case-1-r1"));
			requireThat(corrected.turns.size(), "turns").isEqualTo(2);
			requireThat(corrected.turns.getLast(), "correction").contains("do not satisfy the result schema");

			ScriptedAuthorSession refused = new ScriptedAuthorSession("not json", "not json either");
			try
			{
				author(cleanup, refused).replace(PROBLEM_TYPE, voided);
				throw new AssertionError("Expected the second refusal to fail the job");
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains("not one JSON object");
			}
			requireThat(refused.turns.size(), "turns").isEqualTo(2);

			ScriptedAuthorSession valid = new ScriptedAuthorSession(replacement(voided).toString());
			author(cleanup, valid).replace(PROBLEM_TYPE, voided);
			requireThat(valid.turns.size(), "turns").isEqualTo(1);
		}
	}

	/**
	 * Creates the author whose sessions the script answers.
	 *
	 * @param cleanup removes the author's work directory
	 * @param session the script
	 * @return the author
	 * @throws IOException if the work directory cannot be created
	 */
	private static SessionProblemTypeCaseAuthor author(TemporaryDirectories cleanup, ScriptedAuthorSession session)
		throws IOException
	{
		Path work = cleanup.add(Files.createTempDirectory("author-work"));
		return new SessionProblemTypeCaseAuthor(new ProblemTypeCasesProtocol(TierRig.JSON), session, new FakeRoleAgents(),
			work);
	}

	/**
	 * Builds the response of a set of cases whose first half have the problem type as their correct answer.
	 *
	 * @param count the number of cases
	 * @return the response
	 */
	private static ObjectNode valid(int count)
	{
		ObjectNode response = TierRig.JSON.createObjectNode();
		ArrayNode array = response.putArray("cases");
		for (int i = 1; i <= count; ++i)
		{
			String answer = PROBLEM_TYPE.label();
			if (i > count / 2)
				answer = PROBLEM_TYPE.otherAnswer();
			array.addObject().put("correct_answer", answer).putObject("input").put("assertions", ASSERTIONS);
		}
		return response;
	}

	/**
	 * Builds the response that replaces voided cases.
	 *
	 * @param voided the voided cases
	 * @return the response
	 */
	private static ObjectNode replacement(List<ProblemTypeCase> voided)
	{
		ObjectNode response = TierRig.JSON.createObjectNode();
		ArrayNode array = response.putArray("cases");
		for (ProblemTypeCase original : voided)
			array.addObject().put("correct_answer", original.correctAnswer()).putObject("input").
				put("assertions", ASSERTIONS);
		return response;
	}

	/**
	 * A session port that answers a request's first turn with the first scripted message and, while the request's
	 * follow-up asks for another turn, each later turn with the next scripted message, as a harness session does.
	 */
	private static final class ScriptedAuthorSession implements TierSessions
	{
		private final List<String> messages;
		private final List<String> turns = new ArrayList<>();
		private int sessions;

		/**
		 * Creates the script.
		 *
		 * @param messages the author's replies, in order
		 */
		ScriptedAuthorSession(String... messages)
		{
			this.messages = List.of(messages);
		}

		@Override
		public SessionResult run(SessionRequest request, RoleAgent role, String agent)
		{
			++sessions;
			List<List<String>> responses = new ArrayList<>();
			turns.add(request.turns().getFirst());
			SessionResult.Completed completed = completed(responses, messages.get(0));
			int maxTurns = request.followUp().map(FollowUp::maxTurns).orElse(0);
			for (int i = 0; i < maxTurns; ++i)
			{
				Optional<String> next = request.followUp().orElseThrow().next(completed);
				if (next.isEmpty())
					break;
				turns.add(next.orElseThrow());
				completed = completed(responses, messages.get(turns.size() - 1));
			}
			return completed;
		}

		/**
		 * Records a reply and returns the session after it.
		 *
		 * @param responses the replies of the earlier turns
		 * @param message the reply
		 * @return the session
		 */
		private static SessionResult.Completed completed(List<List<String>> responses, String message)
		{
			responses.add(List.of(message));
			Path none = Path.of("none");
			return new SessionResult.Completed(none, List.copyOf(responses), none, none, "model", null, null, List.of(),
				"none", List.of());
		}
	}
}
