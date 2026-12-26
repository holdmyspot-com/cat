package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.ToolScope;
import com.holdmyspot.cat.common.fakes.test.TestToolScope;
import com.holdmyspot.cat.distribution.bundle.RuleArtifactRouter;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests that the delegation rules have a parent answer an agent family's tier questions again before it sends
 * follow-up work to an existing subagent.
 */
public final class FollowUpTierRecheckTest
{
	/**
	 * A sentence that sends work to the agent that did earlier work, or keeps work with it.
	 */
	private static final Pattern SENDS_TO_EARLIER_AGENT = Pattern.compile(
		"(?i)\\b(send|sends|sent|resume|resumes|remain|remains|stay|stays)\\b[^.]*\\b(same|that) " +
			"(executor|reviewer|planner|research|agent|subagent|delegate)\\b");
	/**
	 * The words with which a passage that sends work to an earlier agent has the questions answered again.
	 */
	private static final Pattern QUESTIONS_ANSWERED_AGAIN = Pattern.compile("(?i)\\bquestions\\b[^.]{0,80}\\bagain\\b");

	/**
	 * An HTML comment, which the build removes from every shipped rule.
	 */
	private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);

	/**
	 * Creates the test.
	 */
	public FollowUpTierRecheckTest()
	{
	}

	/**
	 * Supplies the harnesses whose rules ship.
	 *
	 * @return the name of each harness
	 */
	@DataProvider
	public Object[][] harnesses()
	{
		return new Object[][]{{"claude"}, {"codex"}};
	}

	/**
	 * Verifies that the delegation rule has the parent answer the tier questions of an existing subagent's family
	 * again for the follow-up alone, which is a fix round, a re-review, more research or a revised plan, and then send
	 * the follow-up to that subagent when the answer is its tier, or stop the subagent and launch the tier that the
	 * questions give, with the contract or brief, the commits or the earlier report and the follow-up, and launch that
	 * tier when the subagent can no longer receive a message; that the rule sends an accepted finding of the
	 * requirements review through that recheck and no longer sends it to the same executor agent; and that a
	 * plan-determined repair of a static-analysis finding is follow-up work and not a fixed agent.
	 *
	 * @param harness the name of the harness whose rules to read
	 * @throws IOException        if the bundled rules cannot be copied, routed or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test(dataProvider = "harnesses")
	public void delegationRuleRechecksTierBeforeFollowUp(String harness) throws IOException, URISyntaxException
	{
		// Requirement: R-I124
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"), harness);
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			String delegation = oneLine(Files.readString(include.resolve("delegation.md")));
			requireThat(delegation, harness + ".delegation").
				contains("This covers follow-up work, which is a fix round, a re-review, more research or a revised " +
					"plan.").
				contains("Before you send follow-up work to an existing subagent, answer the tier questions of its " +
					"agent family again for the follow-up alone, from the follow-up's own contract or brief: the " +
					"subagent's tier and the tier of its earlier work select nothing.").
				contains("If the answer is the subagent's tier, send the work to that subagent, which still holds the " +
					"work's context.").
				contains("If it is another tier, stop that subagent through the harness's stop operation and launch an " +
					"agent of the tier that the questions give, with the contract or brief, the commits or the earlier " +
					"report that it needs, and the follow-up.").
				contains("If the subagent can no longer receive a message, launch an agent of the tier that the " +
					"questions give in the same way.").
				contains("is follow-up work with the same allowlist: answer the tier questions of `executor-*` agents " +
					"again for the repair alone and send it as the follow-up paragraph above directs; the finding " +
					"alone is not an escalation to").
				contains("- Answer the agent family's tier questions again before sending follow-up work, such as a " +
					"fix round, a re-review, more research or a revised plan, to an existing subagent, so that the " +
					"follow-up runs on the tier that its own contract or brief selects: on that subagent when it has " +
					"that tier, and on a newly launched agent otherwise.").
				doesNotContain("Send each finding that you accept to the same executor agent").
				doesNotContain("launch a new one of the same tier with the same contract, its commits and the finding").
				doesNotContain("then send the fix to the same executor agent unless the completed contract selects " +
					"another tier").
				doesNotContain("and send it to that delegate only when its contract selects that delegate's agent").
				doesNotContain("remains with that same delegate and allowlist");

			Path delegationRules = include.resolve("delegation");
			requireThat(oneLine(Files.readString(delegationRules.resolve("acceptance.md"))), harness + ".acceptance").
				contains("Send each finding that you accept as follow-up work within its contract and allowlist, as " +
					"`${CAT_PLUGIN_ROOT}/rules/include/common/delegation.md` directs for follow-up work: answer the " +
					"tier questions of `executor-*` agents " +
					"again for the fix alone, and send it to the executor agent that wrote the commits when they " +
					"select its tier.").
				contains("When a finding shows that the task needed a decision that its contract did not settle, " +
					"settle that decision first and answer the questions for the fix against the completed contract.").
				contains("A finding that disputes the design itself, rather than how the commits follow it, is a " +
					"design question: put it to the user, or, when another agent delegated the work to you, to that " +
					"agent, and do not send it to the executor agent.").
				doesNotContain("Send each finding that you accept to the same executor agent");
			String executor = oneLine(Files.readString(delegationRules.resolve("executor-tier-questions.md")));
			requireThat(executor, harness + ".executor").
				contains("Before you send follow-up work to an executor agent that did earlier work, such as a fix for a " +
					"review finding or a task whose result failed its acceptance check, answer these questions again " +
					"for the follow-up alone.").
				contains("Send the work to that agent when the answer is its tier and it can still receive a message, " +
					"because it still holds the work's context; otherwise stop that agent and launch the tier that the " +
					"questions give, as the delegation rule directs for follow-up work.").
				doesNotContain("settle that decision and resend the task to the tier that the completed contract " +
					"selects");
			requireThat(oneLine(Files.readString(delegationRules.resolve("reviewer-tier-questions.md"))),
				harness + ".reviewer").
				contains("Before you send a reviewer's re-review of a fix, answer these questions again for the " +
					"re-review alone, from its own brief.").
				contains("Send it to the same reviewer when the answer is that reviewer's tier and it can still " +
					"receive a message: resuming it reuses its context, and a fresh agent re-reads everything.").
				contains("When the answer is another tier, stop that reviewer and launch the tier that the questions " +
					"give, as the delegation rule directs for follow-up work.").
				doesNotContain("Send a reviewer's re-review of a fix to the same reviewer");
			requireThat(oneLine(Files.readString(delegationRules.resolve("planner-tier-questions.md"))),
				harness + ".planner").
				contains("Before you send a planner follow-up work, such as revised text after a review, answer these " +
					"questions again for the follow-up alone, from its own brief.").
				contains("Send the work to that planner when the answer is its tier and it can still receive a " +
					"message, because it still holds the work's context; otherwise stop that planner and launch the " +
					"tier that the questions give, as the delegation rule directs for follow-up work.");
			requireThat(oneLine(Files.readString(delegationRules.resolve("research-tier-questions.md"))),
				harness + ".research").
				contains("Before you send a research agent follow-up work, such as more research on the same " +
					"question, answer these questions again for the follow-up alone, from its own brief.").
				contains("Send the work to that research agent when the answer is its tier and it can still receive a " +
					"message, because it still holds the work's context; otherwise stop that research agent and " +
					"launch the tier that the questions give, as the delegation rule directs for follow-up work.");
			requireThat(oneLine(Files.readString(delegationRules.resolve("research-agents.md"))),
				harness + ".researchAgents").
				contains("When the agent's report lists more repositories that it needs, clone them, then answer the " +
					"research tier questions again for the follow-up question alone: resume the same agent with a " +
					"message when the answer is its tier, and stop that agent and launch an agent of the tier that " +
					"the questions give when it is not, as the delegation rule directs for follow-up work.").
				doesNotContain("clone them and resume the same agent with a message instead of starting a new one");
		}
	}

	/**
	 * Verifies that no delegation rule that a harness ships, which is the delegation rule and each rule under its
	 * folder, sends follow-up work to the agent that did earlier work, or keeps it with that agent, in a passage that
	 * does not have the tier questions answered again. A passage is a paragraph, or a bullet of a list, without its
	 * comments, which the shipped rules do not hold.
	 *
	 * @param harness the name of the harness whose rules to read
	 * @throws IOException        if the bundled rules cannot be copied, routed or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test(dataProvider = "harnesses")
	public void noRuleSendsFollowUpUnchecked(String harness) throws IOException, URISyntaxException
	{
		// Requirement: R-I124
		try (TemporaryDirectories cleanup = new TemporaryDirectories(); ToolScope scope = new TestToolScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(plugin.resolve("rules"), harness);
			RuleArtifactRouter.route(plugin, scope.yaml());
			Path include = plugin.resolve("rules/include/common");

			List<Path> delegationRules = new ArrayList<>();
			delegationRules.add(include.resolve("delegation.md"));
			try (Stream<Path> files = Files.list(include.resolve("delegation")))
			{
				files.filter(path -> path.toString().endsWith(".md")).forEach(delegationRules::add);
			}
			requireThat(delegationRules, harness + ".delegationRules").size().isGreaterThan(5);

			List<String> unchecked = new ArrayList<>();
			for (Path file : delegationRules)
			{
				String rule = COMMENT.matcher(Files.readString(file)).replaceAll("");
				for (String passage : rule.split("\\n\\s*\\n|\\n(?=- )"))
				{
					String text = oneLine(passage);
					if (SENDS_TO_EARLIER_AGENT.matcher(text).find() && !QUESTIONS_ANSWERED_AGAIN.matcher(text).find())
						unchecked.add(include.relativize(file) + ": " + text);
				}
			}
			requireThat(unchecked, harness + ".unchecked").isEmpty();
		}
	}

	/**
	 * Joins the lines of a rule, so that a sentence matches wherever the rule wraps it.
	 *
	 * @param rule the text of a rule
	 * @return the text with every run of whitespace replaced by one space
	 */
	private static String oneLine(String rule)
	{
		return rule.replaceAll("\\s+", " ");
	}
}
