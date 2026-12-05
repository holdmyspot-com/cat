package com.holdmyspot.cat.common.testng.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.testng.PerCoreThreadCount;
import java.util.List;
import org.testng.ITestContext;
import org.testng.annotations.Test;
import org.testng.xml.XmlSuite;

/**
 * Tests {@link PerCoreThreadCount}. This module's Surefire configuration pins the JVM to 3 CPU cores
 * ({@code -XX:ActiveProcessorCount=3}), so that the expected thread counts do not depend on the machine.
 */
public final class PerCoreThreadCountTest
{
	/**
	 * A suite configured with 3 threads runs 3 threads on each CPU core.
	 */
	@Test
	public void multipliesThreadCountByCores()
	{
		XmlSuite suite = new XmlSuite();
		suite.setThreadCount(3);

		new PerCoreThreadCount().alter(List.of(suite));

		requireThat(suite.getThreadCount(), "threadCount").isEqualTo(9);
	}

	/**
	 * Every suite that TestNG is about to run gets its own thread count multiplied.
	 */
	@Test
	public void multipliesEverySuite()
	{
		XmlSuite first = new XmlSuite();
		first.setThreadCount(2);
		XmlSuite second = new XmlSuite();
		second.setThreadCount(5);

		new PerCoreThreadCount().alter(List.of(first, second));

		requireThat(first.getThreadCount(), "first.threadCount").isEqualTo(6);
		requireThat(second.getThreadCount(), "second.threadCount").isEqualTo(15);
	}

	/**
	 * The build's {@code test.thread.count} is the number of threads per core in the suite that runs this module's
	 * tests, applied once: before TestNG runs the suite, the engine sets the count and the listener, which TestNG finds
	 * through this module's {@code provides} declaration because the tests run on the module path, multiplies it by
	 * the 3 cores that the JVM reports.
	 *
	 * @param context the context of the running suite
	 */
	@Test
	public void runningSuiteUsesThreadsPerCore(ITestContext context)
	{
		int threadsPerCore = Integer.parseInt(System.getProperty("test.thread.count"));

		requireThat(context.getSuite().getXmlSuite().getThreadCount(), "threadCount").
			isEqualTo(threadsPerCore * 3);
	}
}
