package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.distribution.secrets.DistributionMainSecrets;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Tests the root modules that both plugins resolve their bundled Java runtime from.
 */
public final class RuntimeModulesTest
{
	/**
	 * Creates the test.
	 */
	public RuntimeModulesTest()
	{
	}

	/**
	 * Verifies that the bundled runtime does not include {@code jdk.compiler}.
	 */
	@Test
	public void bundledRuntimeOmitsCompiler()
	{
		// Requirement: R-I79
		Set<String> roots = DistributionMainSecrets.getDistributionMainAccess().sharedRoots();
		requireThat(roots, "sharedRoots").doesNotContain("jdk.compiler");
	}
}
