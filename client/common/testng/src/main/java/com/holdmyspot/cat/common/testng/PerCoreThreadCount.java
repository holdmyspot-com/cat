package com.holdmyspot.cat.common.testng;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.List;
import org.testng.IAlterSuiteListener;
import org.testng.xml.XmlSuite;

/**
 * Makes a suite's thread count mean threads per CPU core, so that a build's {@code test.thread.count} scales with
 * the machine that runs it. TestNG runs the {@code alter()} method of this listener after it has applied the thread
 * count that the build configures, so multiplying it here takes effect once per suite
 * (<a href="https://github.com/testng-team/testng/issues/524">TestNG issue 524</a>).
 * <p>
 * TestNG loads this listener through the service registrations that the module descriptor and
 * {@code META-INF/services} declare.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class PerCoreThreadCount implements IAlterSuiteListener
{
	/**
	 * Creates a listener.
	 */
	public PerCoreThreadCount()
	{
	}

	/**
	 * Multiplies each suite's thread count by the number of CPU cores.
	 *
	 * @param suites the suites that TestNG is about to run
	 * @throws NullPointerException if {@code suites} is null
	 */
	@Override
	public void alter(List<XmlSuite> suites)
	{
		requireThat(suites, "suites").isNotNull();

		int cores = Runtime.getRuntime().availableProcessors();
		for (XmlSuite suite : suites)
			suite.setThreadCount(Math.multiplyExact(suite.getThreadCount(), cores));
	}
}
