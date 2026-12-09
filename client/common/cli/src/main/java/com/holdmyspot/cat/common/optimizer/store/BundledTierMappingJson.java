package com.holdmyspot.cat.common.optimizer.store;

import static com.holdmyspot.cat.common.optimizer.store.JsonFields.VERSION;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Converts the tier mapping that CAT bundles, and the pin that a campaign stores for a bundled tier, to and from JSON.
 * <p>
 * Each document starts with {@code format_version}. Keys are snake_case and constants are written by name in lower
 * case. A reader rejects a document that has a field that the format does not define, so that a model or an effort
 * cannot be added to an entry without a new format version.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class BundledTierMappingJson
{
	private static final int FORMAT_VERSION = 1;
	private static final String HARNESS = "harness";
	private static final String ENTRIES = "entries";
	private static final String DEFINITION_DIGESTS = "definition_digests";
	private static final String PROMPT_DIGESTS = "prompt_digests";
	private static final String AGENT = "agent";
	private static final String PROBLEM_TYPE = "problem_type";
	private static final String TIER = "tier";
	private static final String NAME = "name";
	private static final String SHA256 = "sha256";
	private static final String SOURCE = "source";
	private static final String BUNDLED = "bundled";

	/**
	 * Prevents instantiation.
	 */
	private BundledTierMappingJson()
	{
	}

	/**
	 * Converts a mapping to JSON.
	 *
	 * @param json    the JSON mapper
	 * @param mapping the mapping
	 * @return the document
	 * @throws NullPointerException if any argument is null
	 */
	public static ObjectNode write(JsonMapper json, BundledTierMapping mapping)
	{
		requireThat(json, "json").isNotNull();
		requireThat(mapping, "mapping").isNotNull();
		ObjectNode root = json.createObjectNode().put(VERSION, FORMAT_VERSION).put(HARNESS, mapping.harness());
		ArrayNode entries = root.putArray(ENTRIES);
		for (TierProblemType problemType : TierProblemType.values())
		{
			AgentTier tier = mapping.tiers().get(problemType);
			if (tier == null)
				continue;
			entries.addObject().put(AGENT, EnumNames.lowerCase(problemType.role())).
				put(PROBLEM_TYPE, problemType.label()).put(TIER, EnumNames.lowerCase(tier));
		}
		ArrayNode definitions = root.putArray(DEFINITION_DIGESTS);
		mapping.definitions().forEach((name, digest) -> definitions.addObject().put(NAME, name).
			put(SHA256, digest.hex()));
		ArrayNode prompts = root.putArray(PROMPT_DIGESTS);
		mapping.prompts().forEach((role, digest) -> prompts.addObject().put(AGENT, EnumNames.lowerCase(role)).
			put(SHA256, digest.hex()));
		return root;
	}

	/**
	 * Reads a mapping.
	 *
	 * @param root the document
	 * @return the mapping
	 * @throws IllegalArgumentException if the document does not describe a valid mapping
	 */
	public static BundledTierMapping read(JsonNode root)
	{
		JsonFields.requireVersion(root, FORMAT_VERSION);
		TierMappingJson.requireFields(root, Set.of(VERSION, HARNESS, ENTRIES, DEFINITION_DIGESTS, PROMPT_DIGESTS));
		Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
		for (JsonNode entry : JsonFields.elements(root, ENTRIES))
		{
			TierMappingJson.requireFields(entry, Set.of(AGENT, PROBLEM_TYPE, TIER));
			TierProblemType problemType = readProblemType(entry);
			AgentTier tier = EnumNames.parse(JsonFields.text(entry, TIER), AgentTier.class);
			if (tiers.put(problemType, tier) != null)
				throw new IllegalArgumentException(ENTRIES + ": " + problemType.label() + " is listed twice");
		}
		Map<String, Sha256> definitions = new TreeMap<>();
		for (JsonNode digest : JsonFields.elements(root, DEFINITION_DIGESTS))
		{
			TierMappingJson.requireFields(digest, Set.of(NAME, SHA256));
			String name = JsonFields.text(digest, NAME);
			if (definitions.put(name, new Sha256(JsonFields.text(digest, SHA256))) != null)
				throw new IllegalArgumentException(DEFINITION_DIGESTS + ": " + name + " is listed twice");
		}
		Map<RoleAgent, Sha256> prompts = new EnumMap<>(RoleAgent.class);
		for (JsonNode digest : JsonFields.elements(root, PROMPT_DIGESTS))
		{
			TierMappingJson.requireFields(digest, Set.of(AGENT, SHA256));
			RoleAgent role = EnumNames.parse(JsonFields.text(digest, AGENT), RoleAgent.class);
			if (prompts.put(role, new Sha256(JsonFields.text(digest, SHA256))) != null)
				throw new IllegalArgumentException(PROMPT_DIGESTS + ": " + EnumNames.lowerCase(role) + " is listed twice");
		}
		return new BundledTierMapping(JsonFields.text(root, HARNESS), tiers, definitions, prompts);
	}

	/**
	 * Converts the pin of a bundled tier to JSON. A campaign stores it so that the campaign keeps the tier that it
	 * started with even if a newer plugin bundles another one.
	 *
	 * @param json        the JSON mapper
	 * @param harness     the harness
	 * @param problemType the problem type
	 * @param tier        the bundled tier
	 * @return the document
	 * @throws NullPointerException if any argument is null
	 */
	public static ObjectNode writePin(JsonMapper json, String harness, TierProblemType problemType, AgentTier tier)
	{
		requireThat(json, "json").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(problemType, "problemType").isNotNull();
		requireThat(tier, "tier").isNotNull();
		return json.createObjectNode().put(VERSION, FORMAT_VERSION).put(SOURCE, BUNDLED).put(HARNESS, harness).
			put(AGENT, EnumNames.lowerCase(problemType.role())).put(PROBLEM_TYPE, problemType.label()).
			put(TIER, EnumNames.lowerCase(tier));
	}

	/**
	 * Indicates whether a stored pin is the pin of a bundled tier and not of a measured entry.
	 *
	 * @param pin the stored pin
	 * @return {@code true} if the pin is of a bundled tier
	 * @throws NullPointerException if {@code pin} is null
	 */
	public static boolean isPin(JsonNode pin)
	{
		requireThat(pin, "pin").isNotNull();
		return pin.isObject() && pin.has(SOURCE);
	}

	/**
	 * Reads the pin of a bundled tier.
	 *
	 * @param pin         the stored pin
	 * @param harness     the harness that the campaign runs on
	 * @param problemType the problem type that the pin is stored for
	 * @return the tier
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if the pin is malformed or names another harness or problem type
	 */
	public static AgentTier readPin(JsonNode pin, String harness, TierProblemType problemType)
	{
		requireThat(pin, "pin").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		requireThat(problemType, "problemType").isNotNull();
		JsonFields.requireVersion(pin, FORMAT_VERSION);
		TierMappingJson.requireFields(pin, Set.of(VERSION, SOURCE, HARNESS, AGENT, PROBLEM_TYPE, TIER));
		String source = JsonFields.text(pin, SOURCE);
		if (!source.equals(BUNDLED))
			throw new IllegalArgumentException(SOURCE + ": is " + source + ", not " + BUNDLED);
		if (!JsonFields.text(pin, HARNESS).equals(harness))
		{
			throw new IllegalArgumentException(HARNESS + ": the pin is of " + JsonFields.text(pin, HARNESS) +
				", but the campaign runs on " + harness);
		}
		TierProblemType pinned = readProblemType(pin);
		if (pinned != problemType)
		{
			throw new IllegalArgumentException(PROBLEM_TYPE + ": the pin is of " + pinned.label() + ", not " +
				problemType.label());
		}
		return EnumNames.parse(JsonFields.text(pin, TIER), AgentTier.class);
	}

	/**
	 * Reads the problem type of an entry and requires that the entry names the agent that decides it.
	 *
	 * @param node the entry
	 * @return the problem type
	 * @throws IllegalArgumentException if the entry names no agent or problem type, or another agent than the one that
	 *                                  decides the problem type
	 */
	private static TierProblemType readProblemType(JsonNode node)
	{
		TierProblemType problemType = EnumNames.parse(JsonFields.text(node, PROBLEM_TYPE), TierProblemType.class);
		String agent = JsonFields.text(node, AGENT);
		String expected = EnumNames.lowerCase(problemType.role());
		if (!agent.equals(expected))
		{
			throw new IllegalArgumentException(AGENT + ": the problem type " + problemType.label() + " belongs to " +
				expected + ", but the entry names " + agent);
		}
		return problemType;
	}
}
