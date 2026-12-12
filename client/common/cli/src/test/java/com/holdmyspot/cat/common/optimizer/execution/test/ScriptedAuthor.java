package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Plays an author that answers each turn of a session from a list, and sends the turns that the request's follow-up
 * chooses, as a session runner does.
 */
final class ScriptedAuthor
{
	/**
	 * What a session of the scripted author did.
	 *
	 * @param result the completed session, whose responses hold one answer for each turn that was sent
	 * @param sent   the turns that the request's follow-up chose, in order
	 */
	record Session(SessionResult.Completed result, List<String> sent)
	{
	}

	/**
	 * Prevents instantiation.
	 */
	private ScriptedAuthor()
	{
	}

	/**
	 * Runs a session.
	 *
	 * @param request the session's request
	 * @param answers the author's answers, in the order of the turns that it receives
	 * @return the session
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the follow-up chooses more turns than there are answers
	 */
	static Session run(SessionRequest request, List<String> answers)
	{
		requireThat(request, "request").isNotNull();
		requireThat(answers, "answers").isNotNull();
		List<List<String>> responses = new ArrayList<>();
		responses.add(List.of(answers.getFirst()));
		List<String> sent = new ArrayList<>();
		if (request.followUp().isPresent())
		{
			FollowUp followUp = request.followUp().get();
			for (int i = 0; i < followUp.maxTurns(); ++i)
			{
				Optional<String> turn = followUp.next(completed(responses));
				if (turn.isEmpty())
					break;
				requireThat(answers.size(), "answers").isGreaterThan(responses.size());
				sent.add(turn.get());
				responses.add(List.of(answers.get(responses.size())));
			}
		}
		return new Session(completed(responses), sent);
	}

	/**
	 * Returns a completed session.
	 *
	 * @param responses the responses to its turns
	 * @return the session
	 */
	private static SessionResult.Completed completed(List<List<String>> responses)
	{
		Path none = Path.of("none");
		return new SessionResult.Completed(none, List.copyOf(responses), none, none, "model", null, null, List.of(),
			"none", List.of());
	}
}
