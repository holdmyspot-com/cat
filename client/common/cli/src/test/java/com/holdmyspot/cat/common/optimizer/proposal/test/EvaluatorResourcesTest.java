package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;
import java.io.UncheckedIOException;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests the packaged files that CAT's assertion evaluator runs from.
 */
public final class EvaluatorResourcesTest
{
	/**
	 * Creates the test.
	 */
	public EvaluatorResourcesTest()
	{
	}

	/**
	 * Verifies that the evaluator's prompt, its response prompt and its result schema are packaged in the evaluator
	 * folder, and that the judge folder of earlier versions is gone.
	 */
	@Test
	public void evaluatorFilesAreInEvaluatorFolder()
	{
		// Requirement: R-L33
		for (String name : List.of("evaluator.md", "response.md", "verdict.schema.json"))
		{
			requireThat(PromptTemplate.load("/optimizer/evaluator/" + name).text(), name).isNotBlank();
		}
		for (String name : List.of("judge.md", "response.md", "verdict.schema.json"))
		{
			try
			{
				PromptTemplate.load("/optimizer/judge/" + name);
				throw new AssertionError("The earlier folder still holds " + name);
			}
			catch (UncheckedIOException _)
			{
				// The file is gone
			}
		}
	}
}
