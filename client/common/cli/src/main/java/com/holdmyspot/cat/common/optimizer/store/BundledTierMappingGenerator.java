package com.holdmyspot.cat.common.optimizer.store;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.json.JsonMapper;

/**
 * Measures the tier of each problem type of a harness and turns the result into the tier mapping that CAT bundles for
 * the harness.
 * <p>
 * The generator is the only code that measures a tier. It measures every problem type once, except the ones that its
 * caller keeps from an earlier measurement, at the bindings that the plugin's agent definitions give now, and writes
 * the mapping only if every problem type has a tier that answered every problem type case correctly. Otherwise it
 * writes nothing and names each problem type that has none, with each tier's count of correct answers and the cases
 * that it answered wrongly. It never bundles the best-scoring tier. The release step runs it once for each harness.
 * <p>
 * The mapping also records the model and the effort that the harness reported for the sessions of each tier that an
 * entry names, so that a later session that runs on another model shows that the harness moved a model alias that the
 * tier's agent definition binds. A problem type that the caller keeps from an earlier measurement was not observed, so
 * it records none.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class BundledTierMappingGenerator
{
	/**
	 * Measures the tier of one problem type.
	 */
	@FunctionalInterface
	public interface Measurer
	{
		/**
		 * Measures a problem type.
		 *
		 * @param problemType the problem type
		 * @return the entry that the measurement found
		 * @throws IOException          if the contract author or a session fails, or a session does not complete
		 * @throws InterruptedException if the thread is interrupted
		 */
		TierMappingEntry measure(TierProblemType problemType) throws IOException, InterruptedException;
	}

	/**
	 * Prevents instantiation.
	 */
	private BundledTierMappingGenerator()
	{
	}

	/**
	 * Measures every problem type of a harness and builds the bundled mapping from the result.
	 *
	 * @param harness      the harness's command name
	 * @param measurer     measures one problem type on the harness
	 * @param agentsFolder the plugin's agents folder, whose definitions the measurement ran with
	 * @param extension    the extension of the harness's agent definitions, without the dot
	 * @return the mapping
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a measurement fails, no tier of a problem type answered every problem type case
	 *                              correctly, a definition cannot be read, or the sessions of one tier agent ran on
	 *                              different models for different problem types. The message of the second case names
	 *                              each such problem type.
	 * @throws InterruptedException if the thread is interrupted
	 */
	public static BundledTierMapping generate(String harness, Measurer measurer, Path agentsFolder, String extension)
		throws IOException, InterruptedException
	{
		return generate(harness, Map.of(), measurer, agentsFolder, extension);
	}

	/**
	 * Builds the bundled mapping of a harness from tiers that an earlier measurement found and the measurement of every
	 * other problem type.
	 * <p>
	 * A kept problem type is not measured, and its tier goes into the mapping as given. The mapping records the digests
	 * of the definitions and prompts that exist now for every problem type, the kept ones included, so the caller
	 * answers for the kept tiers having been measured with them.
	 *
	 * @param harness      the harness's command name
	 * @param kept         the tier of each problem type that is not measured again
	 * @param measurer     measures one problem type on the harness
	 * @param agentsFolder the plugin's agents folder, whose definitions the measurement ran with
	 * @param extension    the extension of the harness's agent definitions, without the dot
	 * @return the mapping
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a measurement fails, no tier of a problem type answered every problem type case
	 *                              correctly, a definition cannot be read, or the sessions of one tier agent ran on
	 *                              different models for different problem types. The message of the second case names
	 *                              each such problem type.
	 * @throws InterruptedException if the thread is interrupted
	 */
	public static BundledTierMapping generate(String harness, Map<TierProblemType, AgentTier> kept, Measurer measurer,
		Path agentsFolder, String extension) throws IOException, InterruptedException
	{
		requireThat(harness, "harness").isNotBlank();
		requireThat(kept, "kept").isNotNull();
		requireThat(measurer, "measurer").isNotNull();
		requireThat(agentsFolder, "agentsFolder").isNotNull();
		requireThat(extension, "extension").isNotBlank();
		Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
		Map<String, ResolvedModel> models = new TreeMap<>();
		List<String> failed = new ArrayList<>();
		for (TierProblemType problemType : TierProblemType.values())
		{
			AgentTier keptTier = kept.get(problemType);
			if (keptTier != null)
			{
				tiers.put(problemType, keptTier);
				continue;
			}
			TierMappingEntry entry = measurer.measure(problemType);
			if (entry.passed())
			{
				tiers.put(problemType, entry.tier());
				record(models, entry);
			}
			else
				failed.add(noPassNotice(entry));
		}
		if (!failed.isEmpty())
		{
			throw new IOException("The tier mapping of " + harness + " cannot be bundled. " +
				String.join(" ", failed));
		}
		return new BundledTierMapping(harness, tiers, TierMappingDigests.definitionDigests(agentsFolder, extension),
			TierMappingDigests.promptDigests(), models);
	}

	/**
	 * Records the model and effort that the harness reported for the tier that an entry passed at.
	 *
	 * @param models the models recorded so far, by agent name
	 * @param entry  an entry that passed
	 * @throws IOException if the sessions of the same tier agent ran on another model or effort for another problem type
	 */
	private static void record(Map<String, ResolvedModel> models, TierMappingEntry entry) throws IOException
	{
		TierRun run = entry.measurement().lastRound().getLast();
		if (run.observedModel() == null)
			return;
		String agent = entry.role().agentName(entry.tier());
		ResolvedModel known = models.get(agent);
		String effort = run.observedEffort();
		if (known != null)
		{
			if (!known.model().equals(run.observedModel()) || known.effort() != null && effort != null &&
				!known.effort().equals(effort))
			{
				throw new IOException("The sessions of " + agent + " ran on different models for different problem " +
					"types: " + known.model() + " and " + run.observedModel() + ", so no one model describes the " +
					"agent. A model alias may have moved during the measurement. Measure again.");
			}
			if (effort == null)
				effort = known.effort();
		}
		models.put(agent, new ResolvedModel(run.observedModel(), effort));
	}

	/**
	 * Describes a problem type whose measurement found no tier that answered every problem type case correctly.
	 * <p>
	 * The notice covers the last round only, the round that decided the entry. When a replacement round ran, that is
	 * the second round, so the notice names the replacement cases and not the void cases that they replaced.
	 *
	 * @param entry the problem type's entry
	 * @return the notice, which names the problem type, each tier's number of correct answers in the last round and the
	 *         cases that it answered wrongly in that round
	 * @throws NullPointerException     if {@code entry} is null
	 * @throws IllegalArgumentException if the entry passed
	 */
	public static String noPassNotice(TierMappingEntry entry)
	{
		requireThat(entry, "entry").isNotNull();
		if (entry.passed())
			throw new IllegalArgumentException("The entry of " + entry.problemType().label() + " passed");
		List<String> counts = new ArrayList<>();
		for (TierRun run : entry.measurement().lastRound())
		{
			counts.add(run.tier().suffix() + " " + run.correctCount() + " of " + run.answers().size() + " (wrong: " +
				String.join(", ", run.failedCaseIds()) + ")");
		}
		return "No tier answered every problem type case of " + entry.problemType().label() + " correctly. " +
			"Correct answers: " + String.join("; ", counts) + ".";
	}

	/**
	 * Writes a bundled mapping.
	 *
	 * @param json    the JSON mapper
	 * @param mapping the mapping
	 * @param output  the file to write, which is replaced if it exists
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be written
	 */
	public static void write(JsonMapper json, BundledTierMapping mapping, Path output) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(mapping, "mapping").isNotNull();
		requireThat(output, "output").isNotNull();
		String text = json.writerWithDefaultPrettyPrinter().writeValueAsString(BundledTierMappingJson.write(json,
			mapping));
		Files.writeString(output, text + "\n", StandardCharsets.UTF_8);
	}
}
