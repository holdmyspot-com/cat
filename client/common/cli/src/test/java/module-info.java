module com.holdmyspot.cat.common.cli.test
{
	requires transitive com.holdmyspot.cat.common.cli;
	requires io.github.cowwoc.pouch10.core;
	requires io.github.cowwoc.requirements13.java;
	requires tools.jackson.databind;
	requires tools.jackson.dataformat.yaml;
	requires java.management;
	requires jdk.httpserver;
	requires jdk.management;
	requires java.net.http;
	requires org.testng;
	requires org.apache.commons.compress;
	requires ch.qos.logback.classic;
	requires ch.qos.logback.core;
	requires org.slf4j;

	exports com.holdmyspot.cat.common.fakes.test to org.testng, com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test, com.holdmyspot.cat.distribution.test,
		com.holdmyspot.cat.common.installer.test, com.holdmyspot.cat.claude.installer.test;
	exports com.holdmyspot.cat.common.git.test to org.testng;
	exports com.holdmyspot.cat.common.delegation.test to org.testng;
	exports com.holdmyspot.cat.common.facts.test to org.testng;
	exports com.holdmyspot.cat.common.build.test to org.testng;
	exports com.holdmyspot.cat.common.history.test to org.testng;
	exports com.holdmyspot.cat.common.installation.contract.test to com.holdmyspot.cat.claude.layout.test,
		com.holdmyspot.cat.codex.layout.test, com.holdmyspot.cat.common.installer.test;
	exports com.holdmyspot.cat.common.installation.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.adapter.contract.test to com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test;
	exports com.holdmyspot.cat.common.optimizer.adapter.fakes.test to com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test;
	exports com.holdmyspot.cat.common.optimizer.adapter.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.campaign.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.cli.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.contract.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.delivery.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.evidence.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.execution.prompt.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.execution.story.test to org.testng, com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test;
	exports com.holdmyspot.cat.common.optimizer.execution.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.execution.contract.test to com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test;
	exports com.holdmyspot.cat.common.optimizer.hooks.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.inventory.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.lint.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.measurement.test to org.testng, com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test;
	exports com.holdmyspot.cat.common.optimizer.port.contract.test to org.testng, com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test;
	exports com.holdmyspot.cat.common.optimizer.port.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.proposal.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.report.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.statistics.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.store.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.test to org.testng;
	exports com.holdmyspot.cat.common.optimizer.workspace.test to org.testng;
	exports com.holdmyspot.cat.common.release.fakes.test to com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test;
	exports com.holdmyspot.cat.common.release.test to org.testng;
	exports com.holdmyspot.cat.common.runner.contract.test to org.testng, com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test;
	exports com.holdmyspot.cat.common.runner.fakes.test to com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test, com.holdmyspot.cat.codex.installer.test,
		com.holdmyspot.cat.distribution.test;
	exports com.holdmyspot.cat.common.runner.launcher.test to org.testng, com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test;
	exports com.holdmyspot.cat.common.runner.login.test to org.testng;
	exports com.holdmyspot.cat.common.runner.policy.test to org.testng;
	exports com.holdmyspot.cat.common.runner.test to org.testng;
	exports com.holdmyspot.cat.common.test to org.testng, com.holdmyspot.cat.claude.cli.test,
		com.holdmyspot.cat.codex.cli.test, com.holdmyspot.cat.codex.installer.test,
		com.holdmyspot.cat.common.installer.test, com.holdmyspot.cat.claude.installer.test;
}
