package com.holdmyspot.cat.common.optimizer.cli;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The report of an earlier run of {@code generate-tier-mapping}, read so that the next run keeps the pairs that the
 * earlier run found a tier for and measures the others.
 * <p>
 * The report is the JSON that the command printed, whether it wrote the mapping or refused to. It lists each pair of an
 * agent and a problem type with whether a tier answered every problem type case correctly and the tier, and it names
 * the harness whose agents were measured. A pair is kept when the report says that a tier passed it. A pair that the
 * report lists as not passed, or does not list, is measured again.
 * <p>
 * The report records no digest of the agent definitions or prompts that its run measured, so the command cannot tell
 * whether the kept tiers belong to the agents of the build that runs now. {@link #CAVEAT} says so in the new report.
 * <p>
 * <b>Thread Safety:</b> This class is immutable and thread-safe.
 *
 * @param file the report file that was read
 * @param kept the tier of each pair that the report passed, which the next run does not measure
 */
record TierMappingEarlierReport(Path file, Map<TierProblemType, AgentTier> kept)
{
	/**
	 * The name of the field that holds the harness whose agents the run measured.
	 */
	static final String HARNESS = "harness";
	/**
	 * The name of the field that holds the report's pairs.
	 */
	static final String PAIRS = "pairs";
	/**
	 * The name of a pair's field that holds the agent that decides the problem type.
	 */
	static final String AGENT = "agent";
	/**
	 * The name of a pair's field that holds the problem type.
	 */
	static final String PROBLEM_TYPE = "problem_type";
	/**
	 * The name of a pair's field that indicates whether a tier answered every problem type case correctly.
	 */
	static final String PASSED = "passed";
	/**
	 * The name of a pair's field that holds the tier that the pair runs at.
	 */
	static final String TIER = "tier";
	/**
	 * What a run that keeps pairs cannot know about them, which its report tells the operator.
	 */
	static final String CAVEAT = "The kept tiers were measured by the run that wrote the earlier report, with the " +
		"agent definitions and prompts of that run's build. The report records no digest of them, so this command " +
		"cannot check that they are the ones of this build, and the mapping that it writes records the digests of " +
		"this build's definitions and prompts for every pair, the kept ones included. The kept tiers hold only if the " +
		"earlier report comes from the same release build as this run.";
	/**
	 * The most characters of a report's value that a refusal quotes, so that a file that is not a report cannot fill a
	 * message.
	 */
	private static final int MAXIMUM_QUOTED_LENGTH = 64;
	/**
	 * The most bytes that the command reads of a file that it takes for a report. A report holds a few kilobytes: one
	 * line for each tier that ran of each pair.
	 */
	private static final int MAXIMUM_REPORT_BYTES = 1_048_576;

	/**
	 * Creates the kept pairs of an earlier report.
	 *
	 * @param file the report file that was read
	 * @param kept the tier of each pair that the report passed
	 * @throws NullPointerException if any argument is null
	 */
	TierMappingEarlierReport
	{
		requireThat(file, "file").isNotNull();
		requireThat(kept, "kept").isNotNull();
		Map<TierProblemType, AgentTier> keptCopy = new EnumMap<>(TierProblemType.class);
		keptCopy.putAll(kept);
		kept = Collections.unmodifiableMap(keptCopy);
	}

	/**
	 * Reads the earlier report of a run of the same harness.
	 *
	 * @param json    the JSON mapper
	 * @param file    the report file
	 * @param harness the harness that the new run measures
	 * @return the pairs that the report passed
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the file cannot be read, is not a report of {@code generate-tier-mapping},
	 *                                  is the report of another harness, names an agent or problem type that this build
	 *                                  does not measure, lists a pair twice, or keeps a pair at a tier that the harness
	 *                                  does not have. The message names the file and the reason.
	 */
	static TierMappingEarlierReport read(JsonMapper json, Path file, Harness harness)
	{
		requireThat(json, "json").isNotNull();
		requireThat(file, "file").isNotNull();
		requireThat(harness, "harness").isNotNull();
		String prefix = "The earlier report " + file;
		JsonNode root = parse(json, file, prefix);
		String notAReport = prefix + " is not a report of " + TierMappingRelease.COMMAND + ": it ";
		JsonNode named = root.path(HARNESS);
		if (!named.isString())
			throw new IllegalArgumentException(notAReport + "has no " + HARNESS + ".");
		JsonNode pairs = root.path(PAIRS);
		if (!pairs.isArray())
			throw new IllegalArgumentException(notAReport + "has no list of " + PAIRS + ".");
		if (!named.asString().equals(harness.commandName()))
		{
			throw new IllegalArgumentException(prefix + " is a report of " + quote(named.asString()) + ", but this " +
				"run measures " + harness.commandName() + ". Use the report of a " + harness.commandName() + " run.");
		}
		String tierNames = Arrays.stream(AgentTier.values()).map(AgentTier::suffix).
			collect(Collectors.joining(", "));
		Map<TierProblemType, AgentTier> kept = new EnumMap<>(TierProblemType.class);
		Set<TierProblemType> listed = Collections.newSetFromMap(new EnumMap<>(TierProblemType.class));
		for (JsonNode pair : pairs)
		{
			JsonNode agent = pair.path(AGENT);
			JsonNode problemTypeName = pair.path(PROBLEM_TYPE);
			JsonNode passed = pair.path(PASSED);
			if (!agent.isString())
				throw new IllegalArgumentException(notAReport + "lists a pair that has no " + AGENT + ".");
			if (!problemTypeName.isString())
				throw new IllegalArgumentException(notAReport + "lists a pair that has no " + PROBLEM_TYPE + ".");
			if (!passed.isBoolean())
				throw new IllegalArgumentException(notAReport + "lists a pair that has no " + PASSED + " flag.");
			String pairName = quote(agent.asString()) + " / " + quote(problemTypeName.asString());
			TierProblemType problemType = find(agent.asString(), problemTypeName.asString()).orElseThrow(
				() -> new IllegalArgumentException(prefix + " lists the pair " + pairName + ", which this build of " +
					"CAT does not measure. Use a report of the same release build."));
			if (!listed.add(problemType))
			{
				throw new IllegalArgumentException(prefix + " lists the pair " + pairName + " twice, so it does not " +
					"say which result to keep.");
			}
			if (!passed.asBoolean())
				continue;
			JsonNode tier = pair.path(TIER);
			if (!tier.isString())
			{
				throw new IllegalArgumentException(notAReport + "lists the passed pair " + pairName + " with no " +
					TIER + ".");
			}
			AgentTier keptTier = Arrays.stream(AgentTier.values()).filter(candidate ->
				candidate.suffix().equals(tier.asString())).findFirst().orElseThrow(() ->
				new IllegalArgumentException(prefix + " keeps the pair " + pairName + " at the tier " +
					quote(tier.asString()) + ", which is not one of the tiers of " + harness.commandName() + ": " +
					tierNames + "."));
			kept.put(problemType, keptTier);
		}
		return new TierMappingEarlierReport(file, kept);
	}

	/**
	 * Reads and parses a report file.
	 *
	 * @param json   the JSON mapper
	 * @param file   the report file
	 * @param prefix the start of every message about the file
	 * @return the report's document
	 * @throws IllegalArgumentException if the file cannot be read, is longer than {@value #MAXIMUM_REPORT_BYTES} bytes,
	 *                                  is not JSON or is not a JSON object
	 */
	private static JsonNode parse(JsonMapper json, Path file, String prefix)
	{
		byte[] bytes;
		try (InputStream in = Files.newInputStream(file))
		{
			bytes = in.readNBytes(MAXIMUM_REPORT_BYTES + 1);
		}
		catch (IOException e)
		{
			throw new IllegalArgumentException(prefix + " cannot be read (" + e.getClass().getSimpleName() + ").", e);
		}
		String notAReport = prefix + " is not a report of " + TierMappingRelease.COMMAND + ": it ";
		if (bytes.length > MAXIMUM_REPORT_BYTES)
		{
			throw new IllegalArgumentException(notAReport + "is larger than " + MAXIMUM_REPORT_BYTES + " bytes.");
		}
		JsonNode root;
		try
		{
			root = json.readTree(new String(bytes, StandardCharsets.UTF_8));
		}
		catch (JacksonException _)
		{
			throw new IllegalArgumentException(notAReport + "is not JSON.");
		}
		if (!root.isObject())
			throw new IllegalArgumentException(notAReport + "is not a JSON object.");
		return root;
	}

	/**
	 * Finds the problem type that a report's pair names.
	 *
	 * @param agent       the agent that the pair names, spelled as the report spells it
	 * @param problemType the problem type that the pair names, spelled as the report spells it
	 * @return the problem type, or empty if this build measures no pair of that agent and problem type
	 */
	private static Optional<TierProblemType> find(String agent, String problemType)
	{
		return Arrays.stream(TierProblemType.values()).filter(candidate -> candidate.label().equals(problemType) &&
			candidate.role().label().equals(agent)).findFirst();
	}

	/**
	 * Shortens a value of the report so that a refusal can quote it.
	 *
	 * @param value the value
	 * @return {@code value}, or its first {@value #MAXIMUM_QUOTED_LENGTH} characters followed by an ellipsis if it is
	 *         longer
	 */
	private static String quote(String value)
	{
		if (value.length() <= MAXIMUM_QUOTED_LENGTH)
			return value;
		return value.substring(0, MAXIMUM_QUOTED_LENGTH) + "...";
	}
}
