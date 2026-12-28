module com.holdmyspot.cat.codex.cli.test
{
	requires com.holdmyspot.cat.claude.layout;
	requires com.holdmyspot.cat.codex.cli;
	requires com.holdmyspot.cat.codex.installer;
	requires com.holdmyspot.cat.codex.layout;
	requires com.holdmyspot.cat.common.cli;
	requires com.holdmyspot.cat.common.cli.test;
	requires com.holdmyspot.cat.common.installer;
	requires io.github.cowwoc.requirements13.java;
	requires java.net.http;
	requires jdk.httpserver;
	requires tools.jackson.databind;
	requires tools.jackson.dataformat.toml;
	requires org.testng;

	exports com.holdmyspot.cat.codex.measurement.test to org.testng;
	exports com.holdmyspot.cat.codex.optimizer.test to org.testng;
	exports com.holdmyspot.cat.codex.policy.test to org.testng;
	exports com.holdmyspot.cat.codex.runner.test to org.testng;
	exports com.holdmyspot.cat.codex.test to org.testng;
}
