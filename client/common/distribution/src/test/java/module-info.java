module com.holdmyspot.cat.distribution.test
{
	requires com.holdmyspot.cat.distribution;
	requires com.holdmyspot.cat.common.cli;
	requires com.holdmyspot.cat.common.installer;
	requires com.holdmyspot.cat.claude.installer;
	requires com.holdmyspot.cat.codex.installer;
	requires com.holdmyspot.cat.claude.installer.test;
	requires com.holdmyspot.cat.codex.installer.test;
	requires com.holdmyspot.cat.common.cli.test;
	requires com.holdmyspot.cat.common.installer.test;
	requires io.github.cowwoc.requirements13.java;
	requires org.apache.commons.compress;
	requires org.testng;
	requires tools.jackson.databind;
	requires tools.jackson.dataformat.yaml;

	uses com.holdmyspot.cat.common.installer.activation.HarnessIntegration;
	uses com.holdmyspot.cat.common.installer.activation.PluginActivation;
	uses com.holdmyspot.cat.common.installer.fakes.test.HarnessProgram.Factory;

	exports com.holdmyspot.cat.distribution.bundle.test to org.testng;
	exports com.holdmyspot.cat.distribution.license.test to org.testng;
	exports com.holdmyspot.cat.distribution.test to org.testng;
}
