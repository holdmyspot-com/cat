package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Guards that the driver takes the evaluator of an assertion that it evaluates only from the evaluator setting that the
 * contract records. The lint trials, the guard pilot and the audits use the xhigh-tier evaluator by design, as the
 * reference evaluator, so this test reads only the method that the driver's evaluating stages call.
 */
public final class EvaluatorSettingScanTest
{
	private static final Path CERTIFIED_EVALUATORS = Path.of("src/main/java/com/holdmyspot/cat/common/optimizer/" +
		"execution/CertifiedEvaluators.java");
	private static final String SIGNATURE = "AssertionEvaluatorTierResolution of(Contract contract, String testId, " +
		"String assertionId)";

	/**
	 * Creates the test.
	 */
	public EvaluatorSettingScanTest()
	{
	}

	/**
	 * The method that returns the evaluator of an assertion that a trial evaluates neither names the xhigh tier nor
	 * reads the harness's xhigh-tier evaluator, so a missing or stale evaluator setting cannot become an xhigh-tier
	 * evaluator.
	 *
	 * @throws IOException if the source cannot be read
	 */
	@Test
	public void missingSettingHasNoXhighDefault() throws IOException
	{
		// Requirement: R-L25
		String source = Files.readString(CERTIFIED_EVALUATORS);
		int start = source.indexOf(SIGNATURE);
		requireThat(start, "start").isGreaterThanOrEqualTo(0);
		int end = source.indexOf("\n\t}\n", start);
		requireThat(end, "end").isGreaterThan(start);

		String body = source.substring(start, end);

		requireThat(body.toLowerCase(Locale.ROOT), "body").doesNotContain("xhigh");
	}
}
