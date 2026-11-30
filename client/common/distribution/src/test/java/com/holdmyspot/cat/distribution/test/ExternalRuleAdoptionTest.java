package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests that the bundled rules make an agent that evaluates a rule taken from an external source apply backward design
 * and iterative generalization to it, and compare it by content with every rule source before reporting it as new.
 */
public final class ExternalRuleAdoptionTest
{
	/**
	 * The bundled routing index, relative to the class path.
	 */
	private static final String ROUTING = "rules/common/rule-routing.md";
	/**
	 * The bundled rule on backward design, relative to the class path.
	 */
	private static final String BACKWARD_DESIGN = "rules/include/common/backward-design.md";
	/**
	 * The bundled rule on checking assumptions, relative to the class path.
	 */
	private static final String CHECK_ASSUMPTIONS = "rules/include/common/check-assumptions.md";

	/** Creates a test instance. */
	public ExternalRuleAdoptionTest()
	{
	}

	/**
	 * Verifies that backward design and iterative generalization are required for a rule that comes from an external
	 * source and not only for wording the user supplied, including when the user only asks whether to adopt it, and that
	 * the routing index loads the rule for such a recommendation.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void externalRuleGetsBackwardDesign() throws IOException
	{
		String rule = bundled(BACKWARD_DESIGN);
		requireThat(rule, BACKWARD_DESIGN).
			contains("another project's rules, a repository, a document, a web page, or another tool's instructions").
			contains("including when the user only asks whether any candidate should be adopted").
			contains("before recommending, adopting, extending, or editing it");
		String routing = bundled(ROUTING);
		requireThat(routing, ROUTING).contains("lazy load `../include/common/backward-design.md`, then " +
			"`../include/common/design-quality.md`").
			contains("recommending or adopting a rule, guideline, or prompt text taken from an external source, even " +
				"when the user only asks whether to adopt it");
	}

	/**
	 * Verifies that an agent compares a candidate rule by content with every rule source, reports a candidate that
	 * already exists as a duplicate with its location, and names every source it searched before reporting a candidate
	 * as not covered, and that the routing index loads this guidance before such a recommendation.
	 *
	 * @throws IOException if a rule cannot be read
	 */
	@Test
	public void candidateComparedWithEverySource() throws IOException
	{
		String rule = bundled(CHECK_ASSUMPTIONS);
		requireThat(rule, CHECK_ASSUMPTIONS).
			contains("Compare a candidate rule, guideline, or prompt text with each source by content, not only by file " +
				"name").
			contains("report the duplicate with its location").
			contains("name every source searched");
		String routing = bundled(ROUTING);
		requireThat(routing, ROUTING).contains("before recommending that a rule, guideline, or prompt text be adopted, " +
			"added, or created, or reporting one as not covered");
	}

	/**
	 * Reads a bundled rule and collapses its whitespace so that a line break does not split an expected phrase.
	 *
	 * @param name the rule's location on the class path
	 * @return the rule's text
	 * @throws IOException if the rule cannot be read
	 */
	private static String bundled(String name) throws IOException
	{
		List<URL> rules = Collections.list(ExternalRuleAdoptionTest.class.getClassLoader().getResources(name));
		requireThat(rules, name).size().isEqualTo(1);
		try (InputStream in = rules.getFirst().openStream())
		{
			return new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
	}
}
