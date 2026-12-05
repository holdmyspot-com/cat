package com.holdmyspot.cat.common.installer.engine.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import org.testng.ITestContext;
import org.testng.annotations.Test;

/**
 * Verifies the test thread count of a module with a test descriptor, which runs its tests on the module path and so
 * loads the listener of {@code client-common-testng} through that module's {@code provides} declaration. The test
 * module does not {@code require} it: the Java runtime adds a module on the module path that provides a service which
 * a resolved module, here TestNG, uses. A module without a test descriptor loads the listener from the class path, as
 * {@code com.holdmyspot.cat.lifecycle.test.TestThreadCountTest} verifies. This module's Surefire configuration pins the
 * JVM to 3 CPU cores.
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
	 * The build's {@code test.thread.count} is the number of threads per core: TestNG loads the listener of
	 * {@code client-common-testng}, and the suite that runs this module's tests gets that count times the 3 cores that
	 * the JVM reports. Without the dependency on that module the count stays a total.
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
