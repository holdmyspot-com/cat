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
 * Fake sessions of evaluator selection: a contract author that writes evaluator trials and settles disagreements, and
 * an assertion evaluator whose verdict a test decides for each tier, trial and text. The script answers one session at
 * a time, so sessions that run side by side take turns, and a test reads {@link #requests}, {@link #checks} and
 * {@link #everything} only after the sessions it started have ended.
 */
final class SelectionScript implements SelectionSessions
{
	private static final Pattern TRIAL = Pattern.compile("\\[t(\\d+)] Reply");
	private static final Pattern VERSION = Pattern.compile("version (\\d+)");
	private static final Pattern DISAGREEMENT = Pattern.compile(
		"\"id\"\\s*:\\s*\"((?:c\\d+-)?t(\\d+))\".*?\"disagreement\"\\s*:\\s*(true|false)", Pattern.DOTALL);
	private static final Pattern REPLACEMENT = Pattern.compile("class is `([^`]+)` and its kind is `([^`]+)`");
	private static final Pattern REPLACEMENT_VERDICT = Pattern.compile("Its expected verdict is `(pass|fail)`");
	private static final String ALTERED_REQUEST = "altered text for each condition";
	private static final Pattern ALTERED = Pattern.compile("Altered condition (\\d+) of version (\\d+)");
	private static final String REPAIR_REQUEST = "### Refusal analysis";
	/**
	 * The verdict that makes an assertion evaluator answer with the identifier of the assertion's requirement in place of
	 * the assertion's, which CAT refuses.
	 */
	static final String REFUSED = "refused";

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
	 * @param ids           the ids of those trials
	 */
	record Rewriting(int number, int version, List<Integer> disagreements, List<String> ids)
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
	 * What an assertion evaluator session of the wording sensitivity check is asked.
	 *
	 * @param model     the model of the tier that evaluates
	 * @param trial     the trial's number
	 * @param condition the number of the altered text, from 1
	 * @param version   the version of the assertion's text that the altered text was written from, 0 for the original
	 */
	record AlteredEvaluation(String model, int trial, int condition, int version)
	{
	}

	/**
	 * Decides the verdict of an assertion evaluator that reads an altered text.
	 */
	@FunctionalInterface
	interface AlteredEvaluator
	{
		/**
		 * Returns the verdict.
		 *
		 * @param evaluation the evaluation
		 * @return {@code pass} or {@code fail}
		 */
		String verdict(AlteredEvaluation evaluation);
	}

	/**
	 * Decides the final message of a session of the evaluator refusal analyst or of the contract author's assertion
	 * repair.
	 */
	@FunctionalInterface
	interface Answerer
	{
		/**
		 * Returns the session's final message.
		 *
		 * @param turn   the session's turn
		 * @param number how many sessions of the same job ran before it
		 * @return the message
		 */
		String message(String turn, int number);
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
	/**
	 * Every request except those of the wording sensitivity check, in order.
	 */
	final List<SessionRequest> requests = new ArrayList<>();
	/**
	 * The requests of the wording sensitivity check: the sessions that write altered texts and the evaluator sessions
	 * that read them, in order.
	 */
	final List<SessionRequest> checks = new ArrayList<>();
	/**
	 * Every request, in order.
	 */
	final List<SessionRequest> everything = new ArrayList<>();
	private final Object lock = new Object();
	private final Evaluator evaluator;
	private final Rewriter rewriter;
	private final Map<String, Integer> evaluations = new HashMap<>();
	private AlteredEvaluator altering = evaluation ->
		SelectionFixture.opposite(SelectionFixture.expectedOf(evaluation.trial()));
	private int conditions = 2;
	private int rewrites;
	private int trialsWritten = SelectionFixture.TRIALS;
	private UnaryOperator<ObjectNode> authoring = UnaryOperator.identity();
	private UnaryOperator<ObjectNode> certifying = UnaryOperator.identity();
	private UnaryOperator<ObjectNode> replacing = UnaryOperator.identity();
	private int assertionCertifications;
	private int tunings;
	private int replacements;
	private Answerer analyst = (_, _) -> analysis("evaluator_prompt");
	private Answerer repairer = (turn, _) -> repair(turn);
	private int analyses;
	private int repairs;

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
	 * Makes the evaluator trials session write another number of trials.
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
	 * Changes the output of the evaluator trials session.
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
	 * Changes the output of each session that writes trials of assertion certification.
	 *
	 * @param change changes the output
	 * @return this script
	 */
	SelectionScript certifying(UnaryOperator<ObjectNode> change)
	{
		certifying = change;
		return this;
	}

	/**
	 * Changes the output of each session that writes one trial in place of another.
	 *
	 * @param change changes the output
	 * @return this script
	 */
	SelectionScript replacing(UnaryOperator<ObjectNode> change)
	{
		replacing = change;
		return this;
	}

	/**
	 * Makes the sessions that write altered texts write another number of altered texts.
	 *
	 * @param count the number of altered texts
	 * @return this script
	 */
	SelectionScript conditions(int count)
	{
		conditions = count;
		return this;
	}

	/**
	 * Decides the verdicts of the evaluator sessions that read an altered text. Unless it is set, each altered text draws
	 * the verdict that differs from the expected verdict.
	 *
	 * @param decides decides each verdict
	 * @return this script
	 */
	SelectionScript altering(AlteredEvaluator decides)
	{
		altering = decides;
		return this;
	}

	/**
	 * Decides the final message of each session of the evaluator refusal analyst. Unless it is set, the analyst finds the
	 * cause in the evaluator's prompt.
	 *
	 * @param answers decides each message
	 * @return this script
	 */
	SelectionScript analyzing(Answerer answers)
	{
		analyst = answers;
		return this;
	}

	/**
	 * Decides the final message of each assertion repair session. Unless it is set, the repair writes the text
	 * {@code The answer has at most 3 sentences, version N.}, where N is one more than the version of the text that it
	 * repairs.
	 *
	 * @param answers decides each message
	 * @return this script
	 */
	SelectionScript repairing(Answerer answers)
	{
		repairer = answers;
		return this;
	}

	/**
	 * Returns an analysis that finds the cause of a refused answer at a place.
	 *
	 * @param location the place, as the analysis names it
	 * @return the analyst's final message
	 */
	String analysis(String location)
	{
		return fixture.json.writeValueAsString(fixture.json.createObjectNode().
			put("cause_location", location).
			put("cause", "The evaluator answered with the requirement's identifier.").
			put("evidence", "The refused answer's item has the id 'explain_briefly'.").
			put("candidate_text", "Show the assertion's identifier alone."));
	}

	/**
	 * Returns the assertion repair that writes the next version of the text that a repair session repairs.
	 *
	 * @param turn the repair session's turn
	 * @return the session's final message
	 */
	String repair(String turn)
	{
		Matcher text = VERSION.matcher(turn);
		int version = 0;
		if (text.find())
			version = Integer.parseInt(text.group(1));
		return fixture.json.writeValueAsString(fixture.json.createObjectNode().
			put("assertion_text", "The answer has at most 3 sentences, version " + (version + 1) + ".").
			put("reason", "The text no longer leaves room for another identifier."));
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
		synchronized (lock)
		{
			return answer(request);
		}
	}

	/**
	 * Answers one session. The caller holds {@link #lock}.
	 *
	 * @param request the request
	 * @return the result
	 */
	private SessionResult answer(SessionRequest request)
	{
		String turn = request.turns().getFirst();
		everything.add(request);
		if (turn.contains(ALTERED_REQUEST))
		{
			checks.add(request);
			return alteredTexts(turn);
		}
		if (request.role() == SessionRole.EVALUATOR && ALTERED.matcher(turn).find())
		{
			checks.add(request);
			return evaluateAltered(request, turn);
		}
		requests.add(request);
		return switch (request.role())
		{
			case EVALUATOR_TRIALS_AUTHOR -> author(turn);
			case EVALUATOR -> evaluate(request, turn);
			case ASSERTION_REWRITER ->
			{
				if (!turn.contains(REPAIR_REQUEST))
					yield rewrite(turn);
				int number = repairs;
				repairs += 1;
				yield SelectionFixture.completed(repairer.message(turn, number));
			}
			case EVALUATOR_REFUSAL_ANALYST ->
			{
				int number = analyses;
				analyses += 1;
				yield SelectionFixture.completed(analyst.message(turn, number));
			}
			default -> throw new AssertionError("Unexpected session: " + request.role());
		};
	}

	/**
	 * Runs one session of the evaluator trials author. A tuning session writes the trials 0 to 44, the n-th session that
	 * writes 59 trials of assertion certification writes the trials 100n to 100n + 58, and a session that writes one
	 * replacement writes a trial of the class and kind that it names, numbered 10000 and up.
	 *
	 * @param turn the session's turn
	 * @return the result
	 */
	private SessionResult author(String turn)
	{
		int cases = fixture.developmentCases().size();
		ObjectNode trials;
		if (turn.contains("Write exactly 59 evaluator trials"))
		{
			assertionCertifications += 1;
			trials = certifying.apply(fixture.assertionCertification(100 * assertionCertifications, 59, cases));
		}
		else if (turn.contains("Write exactly 1 evaluator trial"))
		{
			Matcher named = REPLACEMENT.matcher(turn);
			if (!named.find())
				throw new AssertionError("The replacement request names no class and kind: " + turn);
			trials = fixture.replacement(replacements, named.group(1), named.group(2), cases);
			replacements += 1;
			Matcher verdict = REPLACEMENT_VERDICT.matcher(turn);
			if (verdict.find())
				((ObjectNode) trials.get("trials").get(0)).put("expected_verdict", verdict.group(1));
			trials = replacing.apply(trials);
		}
		else
		{
			trials = authoring.apply(fixture.trials(1000 * tunings, trialsWritten, cases));
			tunings += 1;
		}
		return SelectionFixture.completed(fixture.json.writeValueAsString(trials));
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
		return SelectionFixture.completed(message(evaluator.verdict(new Evaluation(model, number, version, session))));
	}

	/**
	 * Runs one session that writes altered texts, and writes one for each condition that the script is set to write.
	 *
	 * @param turn the session's turn
	 * @return the result
	 */
	private SessionResult alteredTexts(String turn)
	{
		Matcher text = VERSION.matcher(turn);
		int version = 0;
		if (text.find())
			version = Integer.parseInt(text.group(1));
		ArrayNode array = fixture.json.createArrayNode();
		for (int i = 1; i <= conditions; ++i)
		{
			array.addObject().put("condition", "Condition " + i).put("change", "removed").
				put("text", "Altered condition " + i + " of version " + version + ".");
		}
		return SelectionFixture.completed(fixture.json.writeValueAsString(
			fixture.json.createObjectNode().set("altered_texts", array)));
	}

	/**
	 * Runs one assertion evaluator session that reads an altered text.
	 *
	 * @param request the request
	 * @param turn    its turn
	 * @return the result
	 */
	private SessionResult evaluateAltered(SessionRequest request, String turn)
	{
		Matcher trial = TRIAL.matcher(turn);
		if (!trial.find())
			throw new AssertionError("The evaluator request names no trial: " + turn);
		Matcher altered = ALTERED.matcher(turn);
		if (!altered.find())
			throw new AssertionError("The evaluator request holds no altered text: " + turn);
		return SelectionFixture.completed(message(altering.verdict(new AlteredEvaluation(
			request.profile().model(), Integer.parseInt(trial.group(1)), Integer.parseInt(altered.group(1)),
			Integer.parseInt(altered.group(2))))));
	}

	/**
	 * Returns an assertion evaluator's final message.
	 *
	 * @param verdict {@code pass}, {@code fail} or {@link #REFUSED}
	 * @return the message, which for {@link #REFUSED} decides the requirement's identifier in place of the assertion's
	 */
	private String message(String verdict)
	{
		if (!verdict.equals(REFUSED))
			return fixture.verdictMessage(verdict);
		ObjectNode item = fixture.json.createObjectNode().put("id", fixture.requirement.id()).put("verdict", "pass").
			put("rationale", "The evidence decides it.").putNull("behavior");
		ObjectNode message = fixture.json.createObjectNode();
		message.putArray("assertions").add(item);
		return fixture.json.writeValueAsString(message);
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
		List<String> ids = new ArrayList<>();
		Matcher trials = DISAGREEMENT.matcher(turn);
		while (trials.find())
		{
			if (trials.group(3).equals("true"))
			{
				ids.add(trials.group(1));
				disagreements.add(Integer.parseInt(trials.group(2)));
			}
		}
		int number = rewrites;
		rewrites += 1;
		return SelectionFixture.completed(rewriter.message(new Rewriting(number, version, disagreements, ids)));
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
		for (String id : rewriting.ids())
		{
			settlements.addObject().put("trial_id", id).put("settlement", "rewrite").
				put("reason", "The text left room for the other reading of trial " + id + ".");
		}
		return fixture.json.writeValueAsString(message);
	}
}
