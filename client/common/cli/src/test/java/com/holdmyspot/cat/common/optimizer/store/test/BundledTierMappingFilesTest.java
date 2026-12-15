package com.holdmyspot.cat.common.optimizer.store.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.optimizer.store.BundledTierMapping;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappingJson;
import com.holdmyspot.cat.common.optimizer.store.BundledTierMappings;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the tier mappings that CAT ships for the Claude and Codex harnesses, and the schema of their format.
 */
public final class BundledTierMappingFilesTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String SCHEMA = "optimizer/tier-mapping/bundled-tier-mapping.schema.json";

	/**
	 * Creates the test.
	 */
	public BundledTierMappingFilesTest()
	{
	}

	/**
	 * Returns the harnesses that ship a bundled tier mapping.
	 *
	 * @return the harnesses
	 */
	@DataProvider
	public Object[][] harnesses()
	{
		return new Object[][]
			{
				{"claude"},
				{"codex"}
			};
	}

	/**
	 * Each harness ships a tier mapping that names the harness. The mapping lists a tier for every problem type of both
	 * agents: a release ships no empty mapping, because the release step measures the tiers before it publishes.
	 *
	 * @param harness the harness
	 * @throws IOException if the shipped file cannot be read
	 */
	@Test(dataProvider = "harnesses")
	public void shippedMappingIsComplete(String harness) throws IOException
	{
		// Requirement: R-E28
		BundledTierMapping bundled = BundledTierMappings.load(JSON, harness);

		requireThat(bundled.harness(), "harness").isEqualTo(harness);
		requireThat(bundled.isEmpty(), "isEmpty").isFalse();
		requireThat(bundled.missing(), "missing").isEmpty();
	}

	/**
	 * A harness that ships no tier mapping is an error, not an empty mapping, because a missing file means that the
	 * plugin was built without it.
	 */
	@Test
	public void unknownHarnessIsRefused()
	{
		// Requirement: R-E28
		expectThrows(IOException.class, () -> BundledTierMappings.load(JSON, "unknown"));
	}

	/**
	 * A harness name that could name a file elsewhere is refused.
	 */
	@Test
	public void harnessNameIsNotAPath()
	{
		// Requirement: R-E28
		expectThrows(IllegalArgumentException.class, () -> BundledTierMappings.load(JSON, "../claude"));
	}

	/**
	 * The schema describes the document that the writer produces: the same fields, no others, and each field required.
	 *
	 * @throws IOException if the schema cannot be read
	 */
	@Test
	public void schemaDescribesWrittenDocument() throws IOException
	{
		// Requirement: R-E28
		JsonNode schema;
		try (InputStream stream = BundledTierMappingFilesTest.class.getClassLoader().getResourceAsStream(SCHEMA))
		{
			requireThat(stream, "schema").isNotNull();
			schema = JSON.readTree(stream);
		}
		JsonNode document = BundledTierMappingJson.write(JSON, BundledTierMappingTest.completeWithModels());
		// A mapping generated before the models were recorded lacks them, so the schema does not require them
		Set<String> required = fieldNames(document);
		required.remove("resolved_models");

		requireThat(schema.path("additionalProperties").asBoolean(true), "additionalProperties").isFalse();
		requireThat(names(schema.path("required")), "required").isEqualTo(required);
		requireThat(fieldNames(schema.path("properties")), "properties").isEqualTo(fieldNames(document));
		for (String array : List.of("entries", "definition_digests", "prompt_digests", "resolved_models"))
		{
			JsonNode items = schema.path("properties").path(array).path("items");
			requireThat(items.path("additionalProperties").asBoolean(true), array + "AdditionalProperties").isFalse();
			requireThat(names(items.path("required")), array + "Required").
				isEqualTo(fieldNames(document.path(array).get(0)));
			requireThat(fieldNames(items.path("properties")), array + "Properties").
				isEqualTo(fieldNames(document.path(array).get(0)));
		}
	}

	/**
	 * Returns the strings of an array.
	 *
	 * @param array the array
	 * @return the strings, sorted
	 */
	private static Set<String> names(JsonNode array)
	{
		Set<String> names = new TreeSet<>();
		array.forEach(element -> names.add(element.asString()));
		return names;
	}

	/**
	 * Returns the names of the fields of an object.
	 *
	 * @param object the object
	 * @return the names, sorted
	 */
	private static Set<String> fieldNames(JsonNode object)
	{
		return new TreeSet<>(new ArrayList<>(object.propertyNames()));
	}
}
