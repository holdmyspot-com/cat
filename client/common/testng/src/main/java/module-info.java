/**
 * Test support that a module's TestNG run loads when the module declares a test-scoped dependency on this one, such as
 * the per-core thread count. TestabilityAuditTest fails for a module that declares TestNG without this dependency.
 */
module com.holdmyspot.cat.common.testng
{
	requires io.github.cowwoc.requirements13.java;
	requires org.testng;

	exports com.holdmyspot.cat.common.testng to com.holdmyspot.cat.common.testng.test;

	// A module with a test descriptor, and this module's own tests, run on the module path, where TestNG finds the listener
	// through this declaration because the module path holds this module. A module without a test descriptor runs its tests
	// on the class path, where TestNG finds it through META-INF/services, which a named module ignores.
	provides org.testng.ITestNGListener with com.holdmyspot.cat.common.testng.PerCoreThreadCount;
}
