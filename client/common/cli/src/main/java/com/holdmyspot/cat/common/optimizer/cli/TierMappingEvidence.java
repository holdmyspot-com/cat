package com.holdmyspot.cat.common.optimizer.cli;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeAnswer;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCase;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.execution.TierMeasurement;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The evidence file of a tier mapping measurement: for each problem type that the measurement finished, the problem
 * type cases of each round and each tier's answer to each case, so that a release owner can read why a tier failed.
 * <p>
 * The file is named after the mapping file that the command writes, with {@value #SUFFIX} added, and lies beside it. It
 * holds the harness's command name and, for each problem type, the agent, whether a tier passed, the tier, and each
 * round's cases (the identifier, the correct answer and the input texts that the role's prompt takes) and each tier's
 * model and effort, the model and effort that the harness reported for its sessions, and its answers (the case
 * identifier, the correct answer, the session's answer and whether it was correct).
 * It holds no credential, no authentication evidence and no session transcript.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class TierMappingEvidence
{
	/**
	 * The text that the evidence file's name adds to the name of the mapping file.
	 */
	static final String SUFFIX = ".evidence.json";

	/**
	 * Prevents instantiation.
	 */
	private TierMappingEvidence()
	{
	}

	/**
	 * Returns the evidence file that belongs to a mapping file.
	 *
	 * @param output the mapping file
	 * @return the evidence file, in the folder of {@code output}, whose name is that of {@code output} followed by
	 *         {@value #SUFFIX}
	 * @throws NullPointerException     if {@code output} is null
	 * @throws IllegalArgumentException if {@code output} has no file name
	 */
	static Path fileFor(Path output)
	{
		requireThat(output, "output").isNotNull();
		Path name = output.getFileName();
		requireThat(name, "name").isNotNull();
		return output.resolveSibling(name + SUFFIX);
	}

	/**
	 * Writes the evidence of a measurement, replacing the file if it exists.
	 *
	 * @param json     the JSON mapper
	 * @param file     the file to write
	 * @param harness  the harness's command name
	 * @param measured the problem types that the measurement finished, in the order that it measured them, which may be
	 *                 none
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	static void write(JsonMapper json, Path file, String harness, List<TierMeasurement.Measured> measured)
		throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(file, "file").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(measured, "measured").isNotNull();
		ObjectNode evidence = json.createObjectNode();
		evidence.put("harness", harness);
		ArrayNode problemTypes = evidence.putArray("problem_types");
		for (TierMeasurement.Measured result : measured)
			addProblemType(problemTypes.addObject(), result);
		String text = json.writerWithDefaultPrettyPrinter().writeValueAsString(evidence);
		Files.writeString(file, text + "\n", StandardCharsets.UTF_8);
	}

	/**
	 * Describes one measured problem type.
	 *
	 * @param node   the object to fill
	 * @param result the problem type's measurement
	 */
	private static void addProblemType(ObjectNode node, TierMeasurement.Measured result)
	{
		TierMappingEntry entry = result.entry();
		node.put("problem_type", entry.problemType().label());
		node.put("agent", entry.role().label());
		node.put("passed", entry.passed());
		node.put("tier", entry.tier().suffix());
		ArrayNode rounds = node.putArray("rounds");
		List<List<TierRun>> runs = entry.measurement().rounds();
		List<ProblemTypeCase> voided = entry.measurement().voidedCases();
		List<ProblemTypeCase> finalCases = result.cases().cases();
		for (int i = 0; i < runs.size(); ++i)
		{
			ObjectNode round = rounds.addObject();
			List<ProblemTypeCase> roundCases;
			if (i == runs.size() - 1)
				roundCases = casesOf(runs.get(i), finalCases, voided);
			else
				roundCases = casesOf(runs.get(i), voided, finalCases);
			ArrayNode cases = round.putArray("cases");
			for (ProblemTypeCase problemTypeCase : roundCases)
				addCase(cases.addObject(), problemTypeCase);
			ArrayNode tiers = round.putArray("tiers");
			for (TierRun run : runs.get(i))
				addRun(tiers.addObject(), run);
		}
	}

	/**
	 * Returns the cases that a round ran, in the order that it ran them.
	 * <p>
	 * A round names its cases by identifier only. The first round of a measurement that replaced void cases ran the void
	 * cases, and the last round ran their replacements, so a lookup prefers the list that the round used and falls back
	 * to the other one.
	 *
	 * @param round     the round's runs
	 * @param preferred the cases that the round used when it ran, which are searched first
	 * @param fallback  the other cases of the measurement
	 * @return the round's cases
	 * @throws IllegalStateException if the round answered a case that neither list holds
	 */
	private static List<ProblemTypeCase> casesOf(List<TierRun> round, List<ProblemTypeCase> preferred,
		List<ProblemTypeCase> fallback)
	{
		List<ProblemTypeCase> cases = new ArrayList<>();
		for (ProblemTypeAnswer answer : round.getFirst().answers())
		{
			cases.add(preferred.stream().filter(candidate -> candidate.id().equals(answer.caseId())).findFirst().
				or(() -> fallback.stream().filter(candidate -> candidate.id().equals(answer.caseId())).findFirst()).
				orElseThrow(() -> new IllegalStateException("The problem type case '" + answer.caseId() +
					"' has no text")));
		}
		return cases;
	}

	/**
	 * Describes a problem type case.
	 *
	 * @param node             the object to fill
	 * @param problemTypeCase the case
	 */
	private static void addCase(ObjectNode node, ProblemTypeCase problemTypeCase)
	{
		node.put("id", problemTypeCase.id());
		node.put("correct_answer", problemTypeCase.correctAnswer());
		ObjectNode input = node.putObject("input");
		for (Map.Entry<String, String> text : new TreeMap<>(problemTypeCase.input()).entrySet())
			input.put(text.getKey(), text.getValue());
	}

	/**
	 * Describes one tier's run of a round.
	 *
	 * @param node the object to fill
	 * @param run  the run
	 */
	private static void addRun(ObjectNode node, TierRun run)
	{
		node.put("tier", run.tier().suffix());
		node.put("model", run.model());
		node.put("effort", run.effort());
		node.put("observed_model", run.observedModel());
		node.put("observed_effort", run.observedEffort());
		ArrayNode answers = node.putArray("answers");
		for (ProblemTypeAnswer answer : run.answers())
		{
			answers.addObject().
				put("case_id", answer.caseId()).
				put("correct_answer", answer.correctAnswer()).
				put("answer", answer.answer()).
				put("correct", answer.correct());
		}
	}
}
