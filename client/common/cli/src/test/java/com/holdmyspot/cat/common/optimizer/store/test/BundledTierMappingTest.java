package com.holdmyspot.cat.common.optimizer.store.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingJson;
import com.holdmyspot.cat.common.optimizer.store.ResolvedModel;

import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the format of the tier mapping that CAT bundles for a harness: only the tier of each problem type, keyed by
 * its agent and problem type.
 */
public final class BundledTierMappingTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String HARNESS = "claude";

	/**
	 * Creates the test.
	 */
	public BundledTierMappingTest()
	{
	}

	/**
	 * Builds a bundled mapping that gives every problem type a tier and records the digests of every agent definition
	 * and prompt that the tiers were measured with.
	 *
	 * @return the mapping
	 */
	static BundledTierMapping complete()
	{
		Map<TierProblemType, AgentTier> tiers = new EnumMap<>(TierProblemType.class);
		AgentTier[] all = AgentTier.values();
		int index = 0;
		for (TierProblemType problemType : TierProblemType.values())
		{
			tiers.put(problemType, all[index % all.length]);
			++index;
		}
		Map<String, Sha256> definitions = new TreeMap<>();
		Map<RoleAgent, Sha256> prompts = new EnumMap<>(RoleAgent.class);
		for (RoleAgent role : RoleAgent.values())
		{
			if (role.defaultTier().isEmpty())
				continue;
			prompts.put(role, Sha256.of(role.name().getBytes(StandardCharsets.UTF_8)));
			for (AgentTier tier : AgentTier.values())
			{
				String name = role.agentName(tier);
				definitions.put(name, Sha256.of(name.getBytes(StandardCharsets.UTF_8)));
			}
		}
		return new BundledTierMapping(HARNESS, tiers, definitions, prompts);
	}

	/**
	 * Builds the complete mapping with the model that each tier agent of the assertion linter resolved to when the tiers
	 * were measured, and the effort that the harness reported for the first of them.
	 *
	 * @return the mapping
	 */
	static BundledTierMapping completeWithModels()
	{
		BundledTierMapping base = complete();
		Map<String, ResolvedModel> models = new TreeMap<>();
		for (AgentTier tier : AgentTier.values())
		{
			String effort = null;
			if (tier == AgentTier.LOW)
				effort = "low";
			models.put(RoleAgent.ASSERTION_LINTER.agentName(tier), new ResolvedModel("concrete-" + tier.suffix(), effort));
		}
		return new BundledTierMapping(HARNESS, base.tiers(), base.definitions(), base.prompts(), models);
	}

	/**
	 * A mapping that lists no entry has no tier for any problem type, so a campaign measures every problem type.
	 */
	@Test
	public void emptyMappingHasNoTier()
	{
		// Requirement: R-E28
		BundledTierMapping empty = BundledTierMapping.empty(HARNESS);

		requireThat(empty.isEmpty(), "isEmpty").isTrue();
		requireThat(empty.missing(), "missing").isEqualTo(List.of(TierProblemType.values()));
		for (TierProblemType problemType : TierProblemType.values())
			requireThat(empty.tier(problemType), problemType.label()).isEqualTo(Optional.empty());
	}

	/**
	 * A complete mapping gives the tier of each problem type and misses none.
	 */
	@Test
	public void completeMappingGivesEachTier()
	{
		// Requirement: R-E28
		BundledTierMapping mapping = complete();

		requireThat(mapping.isEmpty(), "isEmpty").isFalse();
		requireThat(mapping.missing(), "missing").isEmpty();
		requireThat(mapping.tier(TierProblemType.RESPONSE_DEPENDS_ON_ACTIONS), "first").
			isEqualTo(Optional.of(AgentTier.LOW));
		requireThat(mapping.tier(TierProblemType.ACTIONS_DEPENDS_ONLY_ON_REPLIES), "second").
			isEqualTo(Optional.of(AgentTier.MEDIUM));
	}

	/**
	 * A mapping survives its JSON form, which holds the agent and the problem type of each entry and no model or
	 * effort.
	 */
	@Test
	public void roundTripsThroughJson()
	{
		// Requirement: R-E28
		BundledTierMapping mapping = complete();

		ObjectNode document = BundledTierMappingJson.write(JSON, mapping);

		requireThat(BundledTierMappingJson.read(document), "roundTrip").isEqualTo(mapping);
		ArrayNode entries = (ArrayNode) document.get("entries");
		requireThat(entries.size(), "entries").isEqualTo(TierProblemType.values().length);
		for (JsonNode entry : entries)
		{
			requireThat(entry.propertyNames().stream().sorted().toList(), "entryFields").
				isEqualTo(List.of("agent", "problem_type", "tier"));
		}
		requireThat(entries.get(0).path("agent").asString(), "agent").isEqualTo("assertion_linter");
		requireThat(entries.get(0).path("problem_type").asString(), "problemType").
			isEqualTo("response_depends_on_actions");
		requireThat(entries.get(0).path("tier").asString(), "tier").isEqualTo("low");
	}

	/**
	 * A document whose entries name another agent than the one that decides the problem type is refused.
	 */
	@Test
	public void entryOfAnotherAgentIsRefused()
	{
		// Requirement: R-E28
		ObjectNode document = BundledTierMappingJson.write(JSON, complete());
		((ObjectNode) document.get("entries").get(0)).put("agent", "trial_failure_classifier");

		IllegalArgumentException thrown = expectThrows(IllegalArgumentException.class, () ->
			BundledTierMappingJson.read(document));

		requireThat(thrown.getMessage(), "message").contains("response_depends_on_actions").
			contains("assertion_linter").contains("trial_failure_classifier");
	}

	/**
	 * A problem type listed twice is refused, because one of the two tiers would silently win.
	 */
	@Test
	public void duplicateEntryIsRefused()
	{
		// Requirement: R-E28
		ObjectNode document = BundledTierMappingJson.write(JSON, complete());
		ArrayNode entries = (ArrayNode) document.get("entries");
		entries.add(entries.get(0).deepCopy());

		IllegalArgumentException thrown = expectThrows(IllegalArgumentException.class, () ->
			BundledTierMappingJson.read(document));

		requireThat(thrown.getMessage(), "message").contains("response_depends_on_actions").contains("twice");
	}

	/**
	 * A field that the format does not define, such as a model or an effort in an entry, is refused.
	 */
	@Test
	public void modelInEntryIsRefused()
	{
		// Requirement: R-E28
		ObjectNode document = BundledTierMappingJson.write(JSON, complete());
		((ObjectNode) document.get("entries").get(0)).put("model", "haiku");

		expectThrows(IllegalArgumentException.class, () -> BundledTierMappingJson.read(document));
	}

	/**
	 * A tier that is not one of the tiers is refused.
	 */
	@Test
	public void unknownTierIsRefused()
	{
		// Requirement: R-E28
		ObjectNode document = BundledTierMappingJson.write(JSON, complete());
		((ObjectNode) document.get("entries").get(0)).put("tier", "xhigh");

		expectThrows(IllegalArgumentException.class, () -> BundledTierMappingJson.read(document));
	}

	/**
	 * A document of another format version is refused.
	 */
	@Test
	public void otherFormatVersionIsRefused()
	{
		// Requirement: R-E28
		ObjectNode document = BundledTierMappingJson.write(JSON, complete());
		document.put("format_version", 2);

		expectThrows(IllegalArgumentException.class, () -> BundledTierMappingJson.read(document));
	}

	/**
	 * A mapping that lists tiers without the digests of the definitions and the prompts that they were measured with is
	 * refused, because the build could not tell whether the tiers went stale.
	 */
	@Test
	public void tiersWithoutDigestsAreRefused()
	{
		// Requirement: R-E28
		ObjectNode document = BundledTierMappingJson.write(JSON, complete());
		ArrayNode digests = (ArrayNode) document.get("definition_digests");
		requireThat(digests.get(0).path("name").asString(), "first").isEqualTo("assertion-linter-high");
		digests.remove(0);

		IllegalArgumentException thrown = expectThrows(IllegalArgumentException.class, () ->
			BundledTierMappingJson.read(document));

		requireThat(thrown.getMessage(), "message").contains("assertion-linter-high");
	}

	/**
	 * A mapping gives the model and the effort that a tier agent resolved to when its tiers were measured, and none for
	 * a tier agent that it did not record.
	 */
	@Test
	public void mappingGivesTheResolvedModel()
	{
		// Requirement: R-I197
		BundledTierMapping mapping = completeWithModels();

		requireThat(mapping.resolved(RoleAgent.ASSERTION_LINTER, AgentTier.LOW), "low").
			isEqualTo(Optional.of(new ResolvedModel("concrete-low", "low")));
		requireThat(mapping.resolved(RoleAgent.ASSERTION_LINTER, AgentTier.HIGH), "high").
			isEqualTo(Optional.of(new ResolvedModel("concrete-high", null)));
		requireThat(mapping.resolved(RoleAgent.TRIAL_FAILURE_CLASSIFIER, AgentTier.LOW), "classifier").
			isEqualTo(Optional.empty());
		requireThat(complete().resolved(RoleAgent.ASSERTION_LINTER, AgentTier.LOW), "unrecorded").
			isEqualTo(Optional.empty());
	}

	/**
	 * The resolved models survive the JSON form, which names each by its agent definition, as the digests do.
	 */
	@Test
	public void resolvedModelsRoundTripThroughJson()
	{
		// Requirement: R-I197
		BundledTierMapping mapping = completeWithModels();

		ObjectNode document = BundledTierMappingJson.write(JSON, mapping);

		requireThat(BundledTierMappingJson.read(document), "roundTrip").isEqualTo(mapping);
		ArrayNode models = (ArrayNode) document.get("resolved_models");
		requireThat(models.size(), "models").isEqualTo(AgentTier.values().length);
		requireThat(models.get(0).propertyNames().stream().sorted().toList(), "fields").
			isEqualTo(List.of("effort", "model", "name"));
		requireThat(models.get(0).path("name").asString(), "name").isEqualTo("assertion-linter-high");
		requireThat(models.get(0).path("model").asString(), "model").isEqualTo("concrete-high");
		requireThat(models.get(0).path("effort").isNull(), "effortIsNull").isTrue();
	}

	/**
	 * A document that predates the resolved models is read as a mapping that recorded none, so that a mapping that was
	 * generated before the models were recorded still loads.
	 */
	@Test
	public void documentWithoutResolvedModelsIsRead()
	{
		// Requirement: R-I197
		ObjectNode document = BundledTierMappingJson.write(JSON, complete());
		document.remove("resolved_models");

		BundledTierMapping mapping = BundledTierMappingJson.read(document);

		requireThat(mapping, "mapping").isEqualTo(complete());
		requireThat(mapping.models(), "models").isEmpty();
	}

	/**
	 * A resolved model of an agent that has no definition digest is refused, because the build could not tell which
	 * definition the model belongs to.
	 */
	@Test
	public void modelOfAnUnknownAgentIsRefused()
	{
		// Requirement: R-I197
		ObjectNode document = BundledTierMappingJson.write(JSON, completeWithModels());
		((ObjectNode) document.get("resolved_models").get(0)).put("name", "assertion-linter-xhigh");

		IllegalArgumentException thrown = expectThrows(IllegalArgumentException.class, () ->
			BundledTierMappingJson.read(document));

		requireThat(thrown.getMessage(), "message").contains("assertion-linter-xhigh");
	}

	/**
	 * An agent listed twice is refused, because one of the two models would silently win.
	 */
	@Test
	public void modelListedTwiceIsRefused()
	{
		// Requirement: R-I197
		ObjectNode document = BundledTierMappingJson.write(JSON, completeWithModels());
		ArrayNode models = (ArrayNode) document.get("resolved_models");
		models.add(models.get(0).deepCopy());

		IllegalArgumentException thrown = expectThrows(IllegalArgumentException.class, () ->
			BundledTierMappingJson.read(document));

		requireThat(thrown.getMessage(), "message").contains("assertion-linter-high").contains("twice");
	}

	/**
	 * A resolved model that names no model is refused.
	 */
	@Test
	public void blankModelIsRefused()
	{
		// Requirement: R-I197
		expectThrows(IllegalArgumentException.class, () -> new ResolvedModel(" ", "low"));
		expectThrows(IllegalArgumentException.class, () -> new ResolvedModel("concrete", " "));
	}

	/**
	 * The pin that a campaign stores for the tier of a problem type names the harness, the agent and the problem type.
	 */
	@Test
	public void pinRoundTrips()
	{
		// Requirement: R-E28
		ObjectNode pin = BundledTierMappingJson.writePin(JSON, HARNESS, TierProblemType.BLOCKING, AgentTier.MEDIUM);

		requireThat(pin.path("agent").asString(), "agent").isEqualTo(EnumNames.lowerCase(RoleAgent.
			TRIAL_FAILURE_CLASSIFIER));
		requireThat(BundledTierMappingJson.readPin(pin, HARNESS, TierProblemType.BLOCKING), "tier").
			isEqualTo(AgentTier.MEDIUM);
		expectThrows(IllegalArgumentException.class, () -> BundledTierMappingJson.readPin(pin, "codex",
			TierProblemType.BLOCKING));
		expectThrows(IllegalArgumentException.class, () -> BundledTierMappingJson.readPin(pin, HARNESS,
			TierProblemType.SELF_RECOVERING));
	}
}
