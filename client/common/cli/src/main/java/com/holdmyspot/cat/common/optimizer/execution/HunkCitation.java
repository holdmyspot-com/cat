package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;

/**
 * The failures and generalization cases that a prompt author's report gives for one changed hunk, which it names by
 * the identifier that CAT assigned to the hunk.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param id the identifier that CAT assigned to the changed hunk, which the report's kinds name
 * @param failures the supplied failure identifiers
 * @param analogous a case requiring the same guidance
 * @param dissimilar the identifier of a confirmed-contract test whose case must not receive the guidance, or null
 *   when the prompt author omitted the evidence; a changed hunk with null cannot be accepted
 */
public record HunkCitation(String id, List<String> failures, String analogous, String dissimilar)
{
	/**
	 * Creates the citation of one hunk.
	 *
	 * @param id the identifier that CAT assigned to the changed hunk
	 * @param failures the supplied failure identifiers
	 * @param analogous a case requiring the same guidance
	 * @param dissimilar the identifier of a confirmed-contract test whose case is excluded from the guidance, or null
	 *   when the prompt author omitted the evidence
	 * @throws NullPointerException if an argument other than {@code dissimilar} or a collection element is null
	 * @throws IllegalArgumentException if the failures are empty or any text is blank
	 */
	public HunkCitation
	{
		requireThat(id, "id").isNotBlank();
		requireThat(failures, "failures").isNotEmpty();
		failures = List.copyOf(failures);
		for (String failure : failures)
			requireThat(failure, "failure").isNotBlank();
		requireThat(analogous, "analogous").isNotBlank();
		if (dissimilar != null)
			requireThat(dissimilar, "dissimilar").isNotBlank();
	}
}
