package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.lang.foreign.MemorySegment;
import java.lang.management.ManagementFactory;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests the JVM options that the build gives the JVM that runs the tests.
 */
public final class TestJvmOptionsTest
{
	/**
	 * Verifies the test JVM runs with shared performance counters disabled. Otherwise it writes
	 * {@code /tmp/hsperfdata_<user>/<pid>}, which another JVM in a separate PID namespace that shares {@code /tmp} and
	 * reuses the same PID would overwrite.
	 */
	@Test
	public void sharedPerformanceMemoryIsDisabled()
	{
		List<String> options = ManagementFactory.getRuntimeMXBean().getInputArguments();

		requireThat(options, "options").contains("-XX:+PerfDisableSharedMem");
	}

	/**
	 * Verifies that the test JVM refuses native access to a module that the build does not grant it, such as this test
	 * module, so that native access from an unexpected module fails a test instead of printing a warning.
	 */
	// The test must call a restricted method to see the JVM refuse it
	@SuppressWarnings("restricted")
	@Test(expectedExceptions = IllegalCallerException.class,
		expectedExceptionsMessageRegExp = ".*com\\.holdmyspot\\.cat\\.common\\.cli\\.test.*")
	public void nativeAccessIsRefusedWithoutGrant()
	{
		// A restricted method that calls no native code
		MemorySegment.NULL.reinterpret(0);
	}
}
