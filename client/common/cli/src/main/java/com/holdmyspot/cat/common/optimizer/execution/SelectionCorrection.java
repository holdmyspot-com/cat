package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;

/**
 * Gives a contract author session of evaluator selection one correction turn when CAT refuses its output. The turn
 * holds the refusal exactly as CAT raises it, and asks for the complete corrected output.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class SelectionCorrection
{
	private static final String RESOURCE = "/optimizer/evaluator-selection/author-correction.md";
	private final PromptTemplate template;

	/**
	 * Reads a session's output the way that its protocol does, and refuses it by throwing.
	 */
	@FunctionalInterface
	interface Reader
	{
		/**
		 * Reads and checks the output of a session.
		 *
		 * @param result the completed session
		 * @throws IOException if CAT refuses the output
		 */
		void read(SessionResult.Completed result) throws IOException;
	}

	/**
	 * Creates the correction.
	 *
	 * @throws UncheckedIOException if the packaged correction prompt cannot be read
	 */
	SelectionCorrection()
	{
		this.template = PromptTemplate.load(RESOURCE);
	}

	/**
	 * Returns the follow-up of a session. It sends the refusal of the session's latest output as one more turn of the
	 * same session, and sends nothing when the output is accepted.
	 *
	 * @param reader reads the output as the session's protocol does
	 * @return the follow-up, which allows one turn
	 * @throws NullPointerException if {@code reader} is null
	 */
	FollowUp followUp(Reader reader)
	{
		requireThat(reader, "reader").isNotNull();
		return result ->
		{
			try
			{
				reader.read(result);
				return Optional.empty();
			}
			catch (IOException e)
			{
				return Optional.of(template.fill(Map.of("refusal", e.getMessage())));
			}
		};
	}
}
