package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests that both plugins offer the skill that reviews and reduces a plan with the user as {@code review-plan}, a name
 * that differs from CAT's {@code plan-review-*} reviewer agents, which do a different job.
 */
public final class ReviewPlanSkillTest
{
	/**
	 * The skill's name.
	 */
	private static final String SKILL = "review-plan";

	/**
	 * Creates the test.
	 */
	public ReviewPlanSkillTest()
	{
	}

	/**
	 * Verifies that each harness's skill layer holds a {@code review-plan} manifest whose {@code name} is
	 * {@code review-plan}, over one shared body in the common skill layer whose title names the skill.
	 *
	 * @throws IOException if the class path cannot be read
	 */
	@Test
	public void reviewPlanSharesOneBody() throws IOException
	{
		List<URL> bodies = resources("skills/" + SKILL + "/first-use.md");
		requireThat(bodies, "bodies").size().isEqualTo(1);
		requireThat(bodies.getFirst().toString(), "body").matches(".*common[-/]skills.*");
		requireThat(read(bodies.getFirst()), "bodyText").startsWith("# Review Plan\n");
		List<String> harnesses = new ArrayList<>();
		for (URL manifest : resources("skills/" + SKILL + "/SKILL.md"))
		{
			harnesses.add(manifest.toString().replaceAll(".*(claude|codex)[-/]skills.*", "$1"));
			requireThat(read(manifest), manifest.toString()).startsWith("---\nname: " + SKILL + "\n").
				contains("\ndescription: Use when the user asks to review");
		}
		requireThat(harnesses, "harnesses").containsExactly(List.of("claude", "codex"));
	}

	/**
	 * Verifies that no skill layer holds a {@code plan-review} skill, whose name matched the reviewer agents'.
	 *
	 * @throws IOException if the class path cannot be read
	 */
	@Test
	public void noLayerHoldsPlanReviewSkill() throws IOException
	{
		requireThat(resources("skills/plan-review/SKILL.md"), "manifests").isEmpty();
		requireThat(resources("skills/plan-review/first-use.md"), "bodies").isEmpty();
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
		return new ArrayList<>(Collections.list(ReviewPlanSkillTest.class.getClassLoader().getResources(name)));
	}

	/**
	 * Reads a resource as UTF-8 text.
	 *
	 * @param resource the resource's location
	 * @return its text
	 * @throws IOException if it cannot be read
	 */
	private static String read(URL resource) throws IOException
	{
		try (InputStream in = resource.openStream())
		{
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
