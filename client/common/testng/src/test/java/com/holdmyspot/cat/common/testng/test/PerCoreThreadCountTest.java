package com.holdmyspot.cat.common.testng.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.testng.PerCoreThreadCount;
import java.util.List;
import org.testng.ITestContext;
import org.testng.annotations.Test;
import org.testng.xml.XmlSuite;

/**
 * Tests {@link PerCoreThreadCount}.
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

		requireThat(suite.getThreadCount(), "threadCount").
			isEqualTo(3 * Runtime.getRuntime().availableProcessors());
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

		int cores = Runtime.getRuntime().availableProcessors();
		requireThat(first.getThreadCount(), "first.threadCount").isEqualTo(2 * cores);
		requireThat(second.getThreadCount(), "second.threadCount").isEqualTo(5 * cores);
	}

	/**
	 * The build's {@code test.thread.count} is the number of threads per core in the suite that runs the build's own
	 * tests, applied once: before TestNG runs the suite, the engine sets the count and the listener loaded by this
	 * module's {@code META-INF/services} entry multiplies it by the number of cores.
	 *
	 * @param context the context of the running suite
	 */
	@Test
	public void runningSuiteUsesThreadsPerCore(ITestContext context)
	{
		int threadsPerCore = Integer.parseInt(System.getProperty("test.thread.count"));

		requireThat(context.getSuite().getXmlSuite().getThreadCount(), "threadCount").
			isEqualTo(threadsPerCore * Runtime.getRuntime().availableProcessors());
	}
}
