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
 * Tests that both plugins offer the skill that reviews and reduces a plan with the user as {@code question-plan}, a
 * name that differs from CAT's {@code planner-*} and {@code requirements-*} agents, which do a different job.
 */
public final class QuestionPlanSkillTest
{
	/**
	 * The skill's name.
	 */
	private static final String SKILL = "question-plan";

	/**
	 * Creates the test.
	 */
	public QuestionPlanSkillTest()
	{
	}

	/**
	 * Verifies that each harness's skill layer holds a {@code question-plan} manifest whose {@code name} is
	 * {@code question-plan}, over one shared body in the common skill layer whose title names the skill.
	 *
	 * @throws IOException if the class path cannot be read
	 */
	@Test
	public void questionPlanSharesOneBody() throws IOException
	{
		List<URL> bodies = resources("skills/" + SKILL + "/first-use.md");
		requireThat(bodies, "bodies").size().isEqualTo(1);
		requireThat(bodies.getFirst().toString(), "body").matches(".*common[-/]skills.*");
		requireThat(read(bodies.getFirst()), "bodyText").startsWith("# Question Plan\n");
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
	 * Verifies that no skill layer holds either former name that the skill or CAT's reviewer agents
	 * carried.
	 *
	 * @throws IOException if the class path cannot be read
	 */
	@Test
	public void noLayerHoldsFormerSkill() throws IOException
	{
		for (String former : List.of("review-" + "plan", "plan-" + "review"))
		{
			requireThat(resources("skills/" + former + "/SKILL.md"), former + "Manifests").isEmpty();
			requireThat(resources("skills/" + former + "/first-use.md"), former + "Bodies").isEmpty();
		}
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
		return new ArrayList<>(Collections.list(QuestionPlanSkillTest.class.getClassLoader().getResources(name)));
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
