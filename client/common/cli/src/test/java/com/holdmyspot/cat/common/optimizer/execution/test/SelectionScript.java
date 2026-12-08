package com.holdmyspot.cat.common.optimizer.execution.test;

import com.holdmyspot.cat.common.optimizer.execution.SelectionSessions;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.function.UnaryOperator;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Fake sessions of evaluator selection: a contract author that writes made-up trials and settles disagreements, and an
 * assertion evaluator whose verdict a test decides for each tier, trial and text.
 */
final class SelectionScript implements SelectionSessions
{
	private static final Pattern TRIAL = Pattern.compile("\\[t(\\d+)] Reply");
	private static final Pattern VERSION = Pattern.compile("version (\\d+)");
	private static final Pattern DISAGREEMENT = Pattern.compile(
		"\"id\"\\s*:\\s*\"t(\\d+)\".*?\"disagreement\"\\s*:\\s*(true|false)", Pattern.DOTALL);

	/**
	 * What an assertion evaluator session is asked.
	 *
	 * @param model   the model of the tier that evaluates
	 * @param trial   the trial's number
	 * @param version the version of the assertion's text, 0 for the original
	 * @param session how many sessions earlier evaluated this trial under this tier and version
	 */
	record Evaluation(String model, int trial, int version, int session)
	{
	}

	/**
	 * What a rewrite session is asked.
	 *
	 * @param number        how many rewrite sessions ran before it
	 * @param version       the version of the assertion's current text
	 * @param disagreements the numbers of the trials on which a verdict differs from the expected verdict
	 */
	record Rewriting(int number, int version, List<Integer> disagreements)
	{
	}

	/**
	 * Decides an assertion evaluator's verdict.
	 */
	@FunctionalInterface
	interface Evaluator
	{
		/**
		 * Returns the verdict.
		 *
		 * @param evaluation the evaluation
		 * @return {@code pass} or {@code fail}
		 */
		String verdict(Evaluation evaluation);
	}

	/**
	 * Decides the contract author's rewrite.
	 */
	@FunctionalInterface
	interface Rewriter
	{
		/**
		 * Returns the rewrite session's final message.
		 *
		 * @param rewriting the rewriting
		 * @return the message
		 */
		String message(Rewriting rewriting);
	}

	final SelectionFixture fixture;
	final List<SessionRequest> requests = new ArrayList<>();
	private final Evaluator evaluator;
	private final Rewriter rewriter;
	private final Map<String, Integer> evaluations = new HashMap<>();
	private int rewrites;
	private int trialsWritten = SelectionFixture.TRIALS;
	private UnaryOperator<ObjectNode> authoring = UnaryOperator.identity();

	/**
	 * Creates a script.
	 *
	 * @param fixture   the fixture
	 * @param evaluator decides each assertion evaluator verdict
	 * @param rewriter  decides each rewrite
	 */
	SelectionScript(SelectionFixture fixture, Evaluator evaluator, Rewriter rewriter)
	{
		this.fixture = fixture;
		this.evaluator = evaluator;
		this.rewriter = rewriter;
	}

	/**
	 * Makes the made-up trials session write another number of trials.
	 *
	 * @param count the number of trials
	 * @return this script
	 */
	SelectionScript writing(int count)
	{
		trialsWritten = count;
		return this;
	}

	/**
	 * Changes the output of the made-up trials session.
	 *
	 * @param change changes the output
	 * @return this script
	 */
	SelectionScript authoring(UnaryOperator<ObjectNode> change)
	{
		authoring = change;
		return this;
	}

	/**
	 * Returns the number of rewrite sessions.
	 *
	 * @return the number
	 */
	int rewrites()
	{
		return rewrites;
	}

	/**
	 * Returns the requests of a role, in order.
	 *
	 * @param role the role
	 * @return the requests
	 */
	List<SessionRequest> requests(SessionRole role)
	{
		return requests.stream().filter(request -> request.role() == role).toList();
	}

	@Override
	public SessionResult run(SessionRequest request)
	{
		requests.add(request);
		String turn = request.turns().getFirst();
		return switch (request.role())
		{
			case MADE_UP_TRIALS_AUTHOR -> SelectionFixture.completed(fixture.json.writeValueAsString(
				authoring.apply(fixture.trials(trialsWritten, fixture.developmentCases().size()))));
			case EVALUATOR -> evaluate(request, turn);
			case ASSERTION_REWRITER -> rewrite(turn);
			default -> throw new AssertionError("Unexpected session: " + request.role());
		};
	}

	/**
	 * Runs one assertion evaluator session.
	 *
	 * @param request the request
	 * @param turn    its turn
	 * @return the result
	 */
	private SessionResult evaluate(SessionRequest request, String turn)
	{
		Matcher trial = TRIAL.matcher(turn);
		if (!trial.find())
			throw new AssertionError("The evaluator request names no trial: " + turn);
		int number = Integer.parseInt(trial.group(1));
		Matcher text = VERSION.matcher(turn);
		int version = 0;
		if (text.find())
			version = Integer.parseInt(text.group(1));
		String model = request.profile().model();
		int session = evaluations.merge(model + "/" + number + "/" + version, 1, Integer::sum) - 1;
		return SelectionFixture.completed(fixture.verdictMessage(
			evaluator.verdict(new Evaluation(model, number, version, session))));
	}

	/**
	 * Runs one rewrite session.
	 *
	 * @param turn its turn
	 * @return the result
	 */
	private SessionResult rewrite(String turn)
	{
		Matcher text = VERSION.matcher(turn);
		int version = 0;
		if (text.find())
			version = Integer.parseInt(text.group(1));
		List<Integer> disagreements = new ArrayList<>();
		Matcher trials = DISAGREEMENT.matcher(turn);
		while (trials.find())
		{
			if (trials.group(2).equals("true"))
				disagreements.add(Integer.parseInt(trials.group(1)));
		}
		int number = rewrites;
		rewrites += 1;
		return SelectionFixture.completed(rewriter.message(new Rewriting(number, version, disagreements)));
	}

	/**
	 * Returns a rewrite that rewrites the text for every disagreement.
	 *
	 * @param fixture    the fixture
	 * @param rewriting  the rewriting
	 * @return the message
	 */
	static String rewriteAll(SelectionFixture fixture, Rewriting rewriting)
	{
		ObjectNode message = fixture.json.createObjectNode();
		message.put("assertion_text", "The answer has at most 3 sentences, version " + (rewriting.version() + 1) + ".");
		message.putArray("measurable_conditions").addObject().put("degree_word", "short").
			put("condition", "at most 3 sentences");
		ArrayNode settlements = message.putArray("settlements");
		for (int trial : rewriting.disagreements())
		{
			settlements.addObject().put("trial_id", "t" + trial).put("settlement", "rewrite").
				put("reason", "The text left room for the other reading of trial " + trial + ".");
		}
		return fixture.json.writeValueAsString(message);
	}
}
