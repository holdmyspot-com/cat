package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tests that neither plugin offers a skill: CAT's procedures are rules that its rule routing reaches, so a harness
 * finds no skill folder in a plugin layer and no {@code skills} entry in a plugin manifest.
 */
public final class NoSkillsShippedTest
{
	/**
	 * Creates the test.
	 */
	public NoSkillsShippedTest()
	{
	}

	/**
	 * Supplies the plugin manifest of each harness.
	 *
	 * @return the class-path name of the manifest
	 */
	@DataProvider
	public Object[][] manifests()
	{
		return new Object[][]{{".claude-plugin/plugin.json"}, {".codex-plugin/plugin.json"}};
	}

	/**
	 * Verifies that a harness's plugin manifest declares no skill folder.
	 *
	 * @param manifest the class-path name of the manifest
	 * @throws IOException if the manifest cannot be read
	 */
	@Test(dataProvider = "manifests")
	public void manifestDeclaresNoSkills(String manifest) throws IOException
	{
		// Requirement: R-I215
		List<URL> locations = resources(manifest);
		requireThat(locations, "locations").size().isEqualTo(1);
		try (TestJvmScope scope = new TestJvmScope(); InputStream in = locations.getFirst().openStream())
		{
			JsonNode root = scope.json().readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
			requireThat(root.has("name"), "hasName").isTrue();
			requireThat(root.has("skills"), "hasSkills").isFalse();
		}
	}

	/**
	 * Verifies that no layer that a plugin is assembled from holds a {@code skills} folder.
	 *
	 * @throws IOException if the class path cannot be read
	 */
	@Test
	public void noLayerHoldsSkills() throws IOException
	{
		// Requirement: R-I215
		requireThat(resources("skills"), "skillFolders").isEmpty();
	}

	/**
	 * Returns every class path location of a resource.
	 *
	 * @param name the resource's name
	 * @return the locations
	 * @throws IOException if the class path cannot be read
	 */
	private static List<URL> resources(String name) throws IOException
	{
		return new ArrayList<>(Collections.list(NoSkillsShippedTest.class.getClassLoader().getResources(name)));
	}
}
