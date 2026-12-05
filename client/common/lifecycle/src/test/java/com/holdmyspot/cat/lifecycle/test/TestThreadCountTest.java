package com.holdmyspot.cat.lifecycle.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import org.testng.ITestContext;
import org.testng.annotations.Test;

/**
 * Verifies the test thread count of a module without a test descriptor, which runs its tests on the class path and
 * so loads the listener of {@code client-common-testng} through that jar's {@code META-INF/services} entry. A module
 * with a test descriptor runs its tests on the module path and loads the listener through the jar's module descriptor,
 * as {@code com.holdmyspot.cat.common.installer.engine.test.TestThreadCountTest} verifies. This module's Surefire
 * configuration pins the JVM to 3 CPU cores.
 */
public final class TestThreadCountTest
{
	/**
	 * Creates a test instance.
	 */
	public TestThreadCountTest()
	{
	}

	/**
	 * The build's {@code test.thread.count} is the number of threads per core: TestNG finds the listener of
	 * {@code client-common-testng} in the class path's {@code META-INF/services}, and the suite that runs this
	 * module's tests gets that count times the 3 cores that the JVM reports.
	 *
	 * @param context the context of the running suite
	 */
	@Test
	public void suiteRunsThreadsPerCore(ITestContext context)
	{
		int threadsPerCore = Integer.parseInt(System.getProperty("test.thread.count"));

		requireThat(context.getSuite().getXmlSuite().getThreadCount(), "threadCount").isEqualTo(threadsPerCore * 3);
	}
}
