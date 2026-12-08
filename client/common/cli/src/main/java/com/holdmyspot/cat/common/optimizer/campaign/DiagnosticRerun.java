package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * The evaluated outcome of one targeted diagnostic rerun of a failing test case.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param verdict the rerun's label
 * @param rationale the evaluator's explanation of the label or, when no evaluator ran, the record of the rerun's
 *   built-in tools
 */
public record DiagnosticRerun(Verdict verdict, String rationale)
{
	/**
	 * Creates a rerun outcome.
	 *
	 * @param verdict the rerun's label
	 * @param rationale the evaluator's explanation of the label or, when no evaluator ran, the record of the rerun's
	 *   built-in tools
	 * @throws NullPointerException if any of the arguments are null
	 */
	public DiagnosticRerun
	{
		requireThat(verdict, "verdict").isNotNull();
		requireThat(rationale, "rationale").isNotNull();
	}
}
