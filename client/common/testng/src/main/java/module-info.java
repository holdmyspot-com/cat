/**
 * Test support that every module's TestNG run loads, such as the per-core thread count.
 */
module com.holdmyspot.cat.common.testng
{
	requires io.github.cowwoc.requirements13.java;
	requires org.testng;

	exports com.holdmyspot.cat.common.testng to com.holdmyspot.cat.common.testng.test;

	// A module that has this module on its class path finds the listener through META-INF/services, and this module's own
	// tests, which run on the module path, find it here.
	provides org.testng.ITestNGListener with com.holdmyspot.cat.common.testng.PerCoreThreadCount;
}
